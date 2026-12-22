package bridge

import (
	"context"
	"crypto/x509"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"syscall"

	"go.mau.fi/mautrix-gmessages/pkg/libgm"
	"go.mau.fi/mautrix-gmessages/pkg/libgm/events"
	"go.mau.fi/mautrix-gmessages/pkg/libgm/gmproto"
	"google.golang.org/protobuf/encoding/protowire"
	"google.golang.org/protobuf/proto"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestRouteDoesNotGuessMissingSIM(t *testing.T) {
	if _, err := route(&gmproto.Conversation{DefaultOutgoingID: "me"}); err == nil {
		t.Fatal("missing SIM route accepted")
	}
}
func TestRouteUsesMatchingOwnParticipant(t *testing.T) {
	conv := &gmproto.Conversation{DefaultOutgoingID: "me2", Participants: []*gmproto.Participant{
		{ID: &gmproto.SmallInfo{ParticipantID: "me1"}, IsMe: true, SimPayload: &gmproto.SIMPayload{SIMNumber: 1}},
		{ID: &gmproto.SmallInfo{ParticipantID: "me2"}, IsMe: true, SimPayload: &gmproto.SIMPayload{SIMNumber: 2}},
	}}
	sim, err := route(conv)
	if err != nil || sim.GetSIMNumber() != 2 {
		t.Fatalf("incorrect SIM: %v %v", sim, err)
	}
}
func TestReadOnlyRouteRejected(t *testing.T) {
	if _, err := route(&gmproto.Conversation{ReadOnly: true}); err == nil {
		t.Fatal("read-only chat accepted")
	}
}
func TestInvalidSessionDoesNotEchoCredential(t *testing.T) {
	_, err := NewClient("private-secret-invalid-json", nil)
	if err == nil || strings.Contains(err.Error(), "private-secret") {
		t.Fatal("bad credential handling")
	}
}
func TestEmptyReactionSetIsExplicit(t *testing.T) {
	raw, err := marshal(&gmproto.Message{MessageID: "m1"})
	if err != nil || !strings.Contains(raw, `"reactions":[]`) {
		t.Fatalf("empty reaction state missing: %s %v", raw, err)
	}
}
func TestCursorRejectsInvalidData(t *testing.T) {
	if _, e := parseCursor("not-json"); e == nil {
		t.Fatal("invalid cursor accepted")
	}
	if c, e := parseCursor(""); c != nil || e != nil {
		t.Fatal("empty cursor not accepted")
	}
}
func TestSettingsPayloadOnlyCarriesReceiptSwitch(t *testing.T) {
	if _, ok := settingsPayload(&gmproto.Settings{}); ok {
		t.Fatal("settings without RCS data forwarded")
	}
	raw, ok := settingsPayload(&gmproto.Settings{RCSSettings: &gmproto.RCSSettings{IsEnabled: true, SendReadReceipts: true}})
	if !ok || raw != `{"rcsEnabled":true,"sendReadReceipts":true}` {
		t.Fatalf("unexpected settings payload: %s", raw)
	}
}
func TestThumbnailJSONSkipsEmptyImages(t *testing.T) {
	raw := thumbnailJSON(&gmproto.GetThumbnailResponse{Thumbnail: []*gmproto.GetThumbnailResponse_Thumbnail{
		{Identifier: "p1", Data: &gmproto.ThumbnailData{ImageBuffer: []byte{1, 2, 3}}},
		{Identifier: "p2", Data: &gmproto.ThumbnailData{}},
	}})
	if raw != `{"p1":"AQID"}` {
		t.Fatalf("unexpected thumbnails: %s", raw)
	}
}
func TestSplitIDsDropsBlanks(t *testing.T) {
	if got := splitIDs(" a, ,b,"); len(got) != 2 || got[0] != "a" || got[1] != "b" {
		t.Fatalf("unexpected ids: %v", got)
	}
}
func TestTypingPayloadCarriesNumberAndState(t *testing.T) {
	raw := typingPayload(&gmproto.TypingData{ConversationID: "c1", User: &gmproto.User{Number: "+15550102000"}, Type: gmproto.TypingTypes_STARTED_TYPING})
	if raw != `{"conversationID":"c1","number":"+15550102000","typing":true}` {
		t.Fatalf("unexpected typing payload: %s", raw)
	}
	if raw := typingPayload(&gmproto.TypingData{ConversationID: "c1"}); raw != `{"conversationID":"c1","number":"","typing":false}` {
		t.Fatalf("unexpected stopped payload: %s", raw)
	}
}
func TestReactionActionsMapToGoogle(t *testing.T) {
	for name, want := range map[string]gmproto.SendReactionRequest_Action{"add": gmproto.SendReactionRequest_ADD, "remove": gmproto.SendReactionRequest_REMOVE, "switch": gmproto.SendReactionRequest_SWITCH} {
		if got, err := reactionAction(name); err != nil || got != want {
			t.Fatalf("%s mapped to %v %v", name, got, err)
		}
	}
	if _, err := reactionAction("replace"); err == nil {
		t.Fatal("unknown action accepted")
	}
}
func TestMediaKeyAcceptsJSONBase64(t *testing.T) {
	for _, raw := range []string{"AAECAwQ=", "AAECAwQ", "-_8="} {
		if k, err := mediaKey(raw); err != nil || len(k) == 0 {
			t.Fatalf("%q: %v", raw, err)
		}
	}
	if _, err := mediaKey(""); err == nil {
		t.Fatal("empty key accepted")
	}
}

func TestPhotoAndTextUseIndependentSubmissions(t *testing.T) {
	media := &gmproto.MediaContent{MediaID: "m1", MimeType: "image/jpeg"}
	for _, caption := range []string{"", "  ", "Synthetic caption\nwith another line"} {
		t.Run(caption, func(t *testing.T) {
			calls := 0
			result, err := sendMediaParts(media, caption, "original-id", func(reply string, parts []*gmproto.MessageInfo) (string, error) {
				calls++
				if len(parts) != 1 {
					t.Fatalf("a mixed request was sent: %v", parts)
				}
				// Only the attachment carries the reply link, so the original isn't quoted twice.
				if want := map[bool]string{true: "original-id", false: ""}[calls == 1]; reply != want {
					t.Fatalf("submission %d has reply %q, want %q", calls, reply, want)
				}
				if calls == 1 {
					if parts[0].GetMediaContent().GetMediaID() != "m1" {
						t.Fatal("photo was not submitted first")
					}
					return "photo-tmp", nil
				}
				if parts[0].GetMessageContent().GetContent() != caption {
					t.Fatal("caption changed")
				}
				return "text-tmp", nil
			})
			want := 1
			if strings.TrimSpace(caption) != "" {
				want = 2
			}
			if err != nil || calls != want || result.MediaTmpID != "photo-tmp" || result.CaptionError != "" {
				t.Fatalf("unexpected submission: %+v %v (%d calls)", result, err, calls)
			}
			if want == 2 && result.CaptionTmpID != "text-tmp" {
				t.Fatal("text transaction identity missing")
			}
		})
	}
}

func TestMediaFailureDoesNotSubmitTextOrRetryPhoto(t *testing.T) {
	calls := 0
	_, err := sendMediaParts(&gmproto.MediaContent{}, "Synthetic caption", "", func(string, []*gmproto.MessageInfo) (string, error) { calls++; return "", errSendOutcomeUnknown })
	if !errors.Is(err, errSendOutcomeUnknown) || calls != 1 {
		t.Fatalf("ambiguous photo was retried or text sent: %v, %d calls", err, calls)
	}
}

func TestCaptionFailureRetainsAcceptedPhotoAndIsNeverRetried(t *testing.T) {
	for _, failure := range []error{errors.New("Google did not accept this message"), errSendOutcomeUnknown} {
		calls := 0
		result, err := sendMediaParts(&gmproto.MediaContent{}, "Synthetic caption", "", func(_ string, parts []*gmproto.MessageInfo) (string, error) {
			calls++
			if calls == 1 {
				return "accepted-photo", nil
			}
			if len(parts) != 1 || parts[0].GetMessageContent() == nil {
				t.Fatal("retry contains photo")
			}
			return "", failure
		})
		if err != nil || calls != 2 || result.MediaTmpID != "accepted-photo" || result.CaptionError != failure.Error() || result.CaptionUncertain != errors.Is(failure, errSendOutcomeUnknown) {
			t.Fatalf("partial acceptance was lost: %+v %v (%d calls)", result, err, calls)
		}
		raw, _ := json.Marshal(result)
		var android map[string]any
		if json.Unmarshal(raw, &android) != nil || android["mediaTmpID"] != "accepted-photo" || android["captionError"] != failure.Error() {
			t.Fatalf("Android cannot recover partial result: %s", raw)
		}
	}
}

func TestSaveStreamWritesAtomicallyAndEnforcesLimit(t *testing.T) {
	dir := t.TempDir()
	ok := filepath.Join(dir, "ok.bin")
	if err := saveStream(strings.NewReader("hello"), ok, 10); err != nil {
		t.Fatal(err)
	}
	if b, _ := os.ReadFile(ok); string(b) != "hello" {
		t.Fatalf("saved %q", b)
	}
	big := filepath.Join(dir, "big.bin")
	if err := saveStream(strings.NewReader("hello world"), big, 5); err == nil {
		t.Fatal("over-limit download accepted")
	}
	if _, err := os.Stat(big); !os.IsNotExist(err) {
		t.Fatal("partial file left behind")
	}
	if _, err := os.Stat(big + ".part"); !os.IsNotExist(err) {
		t.Fatal("temporary file left behind")
	}
	if err := saveStream(strings.NewReader(""), filepath.Join(dir, "empty.bin"), 5); err == nil {
		t.Fatal("empty download accepted")
	}
}
func TestConversationRequestsUseGoogleEnums(t *testing.T) {
	if r := archiveRequest("c1", true); r.GetUpdateData().GetStatus() != gmproto.ConversationStatus_ARCHIVED || r.GetConversationID() != "c1" {
		t.Fatalf("archive: %v", r)
	}
	if r := archiveRequest("c1", false); r.GetUpdateData().GetStatus() != gmproto.ConversationStatus_ACTIVE {
		t.Fatalf("unarchive: %v", r)
	}
	if r := muteRequest("c1", true); r.GetUpdateData().GetMute() != gmproto.ConversationMuteStatus_MUTE {
		t.Fatalf("mute: %v", r)
	}
	conv := &gmproto.Conversation{ConversationID: "c1", Participants: []*gmproto.Participant{
		{ID: &gmproto.SmallInfo{Number: "+15550000000"}, IsMe: true, IsVisible: true},
		{ID: &gmproto.SmallInfo{Number: "+15550102000"}, IsVisible: true}}}
	r, err := blockRequest(conv, "report")
	if err != nil || r.GetAction() != gmproto.ConversationActionStatus_BLOCK_AND_REPORT || r.GetDeleteData().GetPhone() != "+15550102000" || !r.GetAction5().GetField2() {
		t.Fatalf("report: %v %v", r, err)
	}
	if r, _ := blockRequest(conv, "unblock"); r.GetAction() != gmproto.ConversationActionStatus_UNBLOCK || r.GetAction5() != nil {
		t.Fatalf("unblock: %v", r)
	}
	if _, err := blockRequest(conv, "ban"); err == nil {
		t.Fatal("unknown block action accepted")
	}
	group := &gmproto.Conversation{IsGroupChat: true, Participants: conv.Participants}
	if otherPhone(group) != "" {
		t.Fatal("group chats have no single phone")
	}
}

func TestNumbersMustBeInternational(t *testing.T) {
	for _, ok := range []string{"+15550102000", "+447700900123"} {
		if err := validNumber(ok); err != nil {
			t.Fatalf("%s rejected: %v", ok, err)
		}
	}
	for _, bad := range []string{"5550102000", "+1 555", "+1555-010", ""} {
		if validNumber(bad) == nil {
			t.Fatalf("%q accepted", bad)
		}
	}
}
func TestLatestCountStaysInRange(t *testing.T) {
	for in, want := range map[int]int64{-3: 1, 0: 1, 8: 8, 50: 50, 500: 50} {
		if got := latestCount(in); got != want {
			t.Fatalf("latestCount(%d) = %d, want %d", in, got, want)
		}
	}
}

func TestRenameRequestMatchesUpstreamEncoding(t *testing.T) {
	req, err := renameRequest("conv-1", "  Weekend crew ")
	if err != nil {
		t.Fatal(err)
	}
	raw, err := proto.Marshal(req)
	if err != nil {
		t.Fatal(err)
	}
	// Decode field by field: action 17 (field 2), the conversation (field 3), RenameGroupData{name} (field 7).
	var action uint64
	var conv, name string
	for len(raw) > 0 {
		num, typ, n := protowire.ConsumeTag(raw)
		if n < 0 {
			t.Fatalf("bad tag")
		}
		raw = raw[n:]
		switch {
		case num == 2 && typ == protowire.VarintType:
			v, m := protowire.ConsumeVarint(raw)
			action, raw = v, raw[m:]
		case num == 3 && typ == protowire.BytesType:
			v, m := protowire.ConsumeString(raw)
			conv, raw = v, raw[m:]
		case num == 7 && typ == protowire.BytesType:
			inner, m := protowire.ConsumeBytes(raw)
			raw = raw[m:]
			f, ft, k := protowire.ConsumeTag(inner)
			if f != 1 || ft != protowire.BytesType {
				t.Fatalf("rename data has field %d", f)
			}
			name, _ = protowire.ConsumeString(inner[k:])
		default:
			t.Fatalf("unexpected field %d", num)
		}
	}
	if action != 17 || conv != "conv-1" || name != "Weekend crew" {
		t.Fatalf("got action %d, conversation %q, name %q", action, conv, name)
	}
	if _, err := renameRequest("conv-1", "   "); err == nil {
		t.Fatal("an empty name was accepted")
	}
}

func TestNeverLeft(t *testing.T) {
	dial := &net.OpError{Op: "dial", Net: "tcp", Err: syscall.ECONNREFUSED}
	read := &net.OpError{Op: "read", Net: "tcp", Err: syscall.ECONNRESET}
	cases := []struct {
		err  error
		want bool
	}{
		{nil, false},
		{fmt.Errorf("post: %w", dial), true},
		{fmt.Errorf("post: %w", &net.DNSError{Err: "no such host", Name: "instantmessaging-pa.googleapis.com"}), true},
		{fmt.Errorf("post: %w", syscall.ENETUNREACH), true},
		{fmt.Errorf("post: %w", x509.UnknownAuthorityError{}), true},
		{events.RequestError{HTTP: &events.HTTPError{Resp: &http.Response{StatusCode: 503}}}, true},
		{fmt.Errorf("post: %w", read), false},
		{context.DeadlineExceeded, false},
		{libgm.ErrPhoneNotResponding, false},
	}
	for i, c := range cases {
		if got := neverLeft(c.err); got != c.want {
			t.Errorf("case %d (%v): neverLeft = %v, want %v", i, c.err, got, c.want)
		}
	}
}

func TestMarshalFillsNestedIDs(t *testing.T) {
	msg := &gmproto.Message{TmpID: "tmp_1", AnotherMessageID: &gmproto.AnotherMessageID{MessageID: "m-9"}, SomeKindOfGroupID: &gmproto.SomeKindOfGroupID{ConversationID: "c-4"}}
	out, err := marshal(msg)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(out, `"messageID":"m-9"`) || !strings.Contains(out, `"conversationID":"c-4"`) {
		t.Fatalf("nested IDs weren't filled in: %s", out)
	}
	conv := &gmproto.Conversation{SomeKindOfGroupID: &gmproto.SomeKindOfGroupID{ConversationID: "c-5"}, LatestMessageAnotherID: &gmproto.AnotherMessageID{MessageID: "m-1"}}
	out, err = marshal(&gmproto.ListConversationsResponse{Conversations: []*gmproto.Conversation{conv}})
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(out, `"conversationID":"c-5"`) || !strings.Contains(out, `"latestMessageID":"m-1"`) {
		t.Fatalf("nested conversation IDs weren't filled in: %s", out)
	}
	// Top-level IDs, when there, win.
	kept := &gmproto.Message{MessageID: "top", ConversationID: "chat", AnotherMessageID: &gmproto.AnotherMessageID{MessageID: "other"}}
	if out, _ = marshal(kept); !strings.Contains(out, `"messageID":"top"`) {
		t.Fatalf("a top-level ID was replaced: %s", out)
	}
}

func TestCreatedConversationGetsNestedID(t *testing.T) {
	resp := &gmproto.GetOrCreateConversationResponse{Status: gmproto.GetOrCreateConversationResponse_SUCCESS,
		Conversation: &gmproto.Conversation{SomeKindOfGroupID: &gmproto.SomeKindOfGroupID{ConversationID: "new-7"}}}
	fillMissingIDs(resp)
	if resp.GetConversation().GetConversationID() != "new-7" {
		t.Fatalf("a new conversation's nested ID wasn't used: %q", resp.GetConversation().GetConversationID())
	}
}

func TestParseChatForSendHoldsEncryptedRCSChatsToRCS(t *testing.T) {
	rcs := `{"conversationID":"c1","type":"RCS","sendMode":"SEND_MODE_AUTO","mcForceRCS":true}`
	conv, force, err := parseChatForSend(rcs)
	if err != nil || conv.GetConversationID() != "c1" || !force {
		t.Fatalf("encrypted RCS chat: conv=%v force=%v err=%v", conv, force, err)
	}
	if _, force, _ := parseChatForSend(`{"conversationID":"c2","type":"RCS","sendMode":"SEND_MODE_AUTO"}`); force {
		t.Fatal("a chat the app didn't mark was held to RCS")
	}
	if _, force, _ := parseChatForSend(`{"conversationID":"c3","type":"SMS","mcForceRCS":true}`); force {
		t.Fatal("an SMS chat was held to RCS")
	}
	if _, force, _ := parseChatForSend(`{"conversationID":"c4","type":"RCS","sendMode":"SEND_MODE_XMS","mcForceRCS":true}`); force {
		t.Fatal("a chat set to text was held to RCS")
	}
	if _, _, err := parseChatForSend(`{"conversationID":"c5","type":"RCS","mcForceRCS":false}`); err != nil {
		t.Fatalf("the app's key wasn't removed before reading the chat: %v", err)
	}
}

func TestGroupMemberRequests(t *testing.T) {
	me := &gmproto.Participant{IsMe: true, ID: &gmproto.SmallInfo{ParticipantID: "me", Number: "+15550000000"}}
	rowan := &gmproto.Participant{ID: &gmproto.SmallInfo{ParticipantID: "g1", Number: "+15557770101"}}
	group := &gmproto.Conversation{ConversationID: "c1", Type: gmproto.ConversationType_RCS, IsGroupChat: true, Participants: []*gmproto.Participant{me, rowan}}
	sim := &gmproto.SIMPayload{}

	add, err := addMemberRequest(group, " +15557770102 ", sim)
	if err != nil || add.GetConversationID() != "c1" || add.GetParticipant().GetNumber() != "+15557770102" || add.GetParticipant().GetMysteriousInt() != 2 || add.GetSIMPayload() != sim {
		t.Fatalf("add request: %v %v", add, err)
	}
	if _, err := addMemberRequest(group, "+15557770101", sim); err == nil {
		t.Fatal("adding someone already in the group should be refused")
	}
	remove, err := removeMemberRequest(group, "g1")
	if err != nil || remove.GetConversationRef().GetConversationID() != "c1" || remove.GetParticipant().GetParticipantID() != "g1" {
		t.Fatalf("remove request: %v %v", remove, err)
	}
	if _, err := removeMemberRequest(group, "me"); err == nil {
		t.Fatal("removing yourself should go through Leave, not remove")
	}
	mms := &gmproto.Conversation{ConversationID: "c2", Type: gmproto.ConversationType_SMS, IsGroupChat: true, Participants: []*gmproto.Participant{me, rowan}}
	if _, err := addMemberRequest(mms, "+15557770102", sim); err == nil {
		t.Fatal("an MMS group can't change who's in it")
	}
}
