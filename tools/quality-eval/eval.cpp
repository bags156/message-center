// Runs the app's stronger-translation core (quality-native/quality_core.cpp) over a corpus of casual
// messages, under prompt variants, recording every output and how long it took; and times messages
// that start fresh (as before) against ones that keep the instruction processed (as now).
// A developer tool: synthetic messages only; nothing here runs in the app.
#include "quality_core.h"
#include <chrono>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>

struct Case { std::string id, from, to, previous, text; };

static std::string language(const std::string& code) {
    if (code == "en") return "English";
    if (code == "es") return "Spanish";
    if (code == "es-MX") return "Mexican Spanish";
    return code;
}

// Must match QualityPlan.prefix(from, to, casual) in the app exactly: "casual" is the prompt the app
// uses for what you send, "plain" (TranslateGemma's own prompt) for what you read and as the fallback.
// The app also tidies Spanish output afterwards (QualityPlan.tidy: one gender form, closed ¡ ¿).
static std::string prefix(const std::string& variant, const Case& c) {
    const std::string& from = c.from; const std::string& to = c.to;
    std::string s = language(from), t = language(to);
    std::string head = "<start_of_turn>user\nYou are a professional " + s + " (" + from + ") to " + t + " (" + to + ") translator. Your goal is to accurately convey the meaning and nuances of the original " + s + " text while adhering to " + t + " grammar, vocabulary, and cultural sensitivities.\n";
    std::string extra;
    if (variant == "casual" || variant == "casual3") {
        extra = variant == "casual"
            ? "This is a casual text message between friends or family. Translate it the way a native speaker would text it, keeping its tone, and translate slang and idioms by what they mean."
            : "This is a casual text message between friends or family. Translate it the way a native speaker would text it, keeping its tone and how strong it is. Take words at their ordinary meaning unless they're clearly slang (a score in a game or on a test is points, not luck).";
        if (to == "es") {
            extra += " Use Latin American Spanish, with tú, and ustedes for more than one person. When it isn't clear whether someone is a man or a woman, use the masculine form."
                     " Call a friend man, dude or bro the Latin American way (amigo, hermano), never tío or tía, which only mean uncle and aunt there.";
            if (variant == "casual3") extra += " Never use words only said in Spain, like guay, mola, flipar, petarlo, qué pasada or vosotros.";
        }
        extra += " Keep every emoji exactly as it is.\n";
    } else if (variant == "reading2") {
        extra = "This is a text message between friends or family. Translate it into the everyday American English a friend would text, keeping its tone and how strong it is: swearing and teasing stay, no softer and no stronger (between friends, puta is bitch, wey is dude, pendejo is idiot or dumbass).\n";
    }
    return head + extra + "Produce only the " + t + " translation, without any additional explanations or commentary. Please translate the following " + s + " text into " + t + ":\n\n\n";
}

static const std::string SUFFIX = "<end_of_turn>\n<start_of_turn>model\n";

static std::string json(const std::string& s) {
    std::string out = "\"";
    for (unsigned char ch : s) {
        if (ch == '"') out += "\\\""; else if (ch == '\\') out += "\\\\"; else if (ch == '\n') out += "\\n"; else if (ch == '\t') out += "\\t";
        else if (ch < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", ch); out += b; } else out += (char)ch;
    }
    return out + "\"";
}

int main(int argc, char** argv) {
    if (argc < 4) { std::cerr << "usage: quality_eval model.gguf cases.tsv out.jsonl [speed]\n"; return 2; }
    // QUALITY_REPACK=1: weights rearranged for this CPU at load. QUALITY_THREADS=n: fixed thread count.
    bool repack = getenv("QUALITY_REPACK") && std::string(getenv("QUALITY_REPACK")) == "1";
    int threads = getenv("QUALITY_THREADS") ? atoi(getenv("QUALITY_THREADS")) : 0;
    bool speedOnly = argc > 4 && std::string(argv[4]) == "speed";
    std::vector<Case> cases;
    std::ifstream in(argv[2]); std::string line;
    while (std::getline(in, line)) {
        if (line.empty() || line[0] == '#') continue;
        std::vector<std::string> f; std::stringstream ss(line); std::string part;
        while (std::getline(ss, part, '\t')) f.push_back(part);
        while (f.size() < 5) f.push_back("");
        cases.push_back({f[0], f[1], f[2], f[3], f[4]});
    }
    std::ofstream out(argv[3]);
    auto never = [] { return false; };
    auto loadStart = std::chrono::steady_clock::now();
    QualityModel model(argv[1], repack, threads);
    // Warm up, so the timings below don't include reading the model in.
    model.translate(prefix("casual", cases[0]), cases[0].text, SUFFIX, never);
    out << "{\"kind\":\"load\",\"ms\":" << std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - loadStart).count() << "}\n";
    // Speed: the same messages starting fresh each time (as before), then keeping the instruction (as
    // now), alternating directions the way a conversation does (their Spanish in, your English out).
    std::vector<const Case*> toSpanish, toEnglish, alternating;
    for (const Case& c : cases) (c.to == "es" ? toSpanish : toEnglish).push_back(&c);
    for (size_t i = 0; i < 5 && i < toSpanish.size() && i < toEnglish.size(); i++) { alternating.push_back(toEnglish[i]); alternating.push_back(toSpanish[i]); }
    for (const char* mode : {"fresh", "kept"}) {
        for (size_t i = 0; i < alternating.size(); i++) {
            const Case& c = *alternating[i];
            if (std::string(mode) == "fresh") model.forget();
            auto t0 = std::chrono::steady_clock::now();
            std::string said = model.translate(prefix(c.to == "es" ? "casual" : "plain", c), c.text, SUFFIX, never);
            long ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
            out << "{\"kind\":\"speed\",\"mode\":\"" << mode << "\",\"id\":" << json(c.id) << ",\"ms\":" << ms << ",\"reused\":" << model.reused() << ",\"processed\":" << model.processed()
                << ",\"written\":" << model.written() << ",\"promptMs\":" << model.promptMs() << ",\"writeMs\":" << model.writeMs()
                << ",\"threads\":" << model.threads() << ",\"repack\":" << (repack ? "true" : "false") << ",\"output\":" << json(said) << "}\n";
            out.flush();
        }
    }
    if (speedOnly) return 0;
    // Naturalness: every message under each prompt variant (context only where there's a previous message).
    // What you read: "plain" (now) and "reading2". What you send: "plain", "casual" (now) and "casual3".
    for (const char* variant : {"plain", "reading2", "casual", "casual3"}) {
        for (const Case& c : cases) {
            bool sending = c.from == "en";
            std::string v = variant;
            if (v == "reading2" && sending) continue;
            if ((v == "casual" || v == "casual3") && !sending) continue;
            std::string said, error;
            auto t0 = std::chrono::steady_clock::now();
            try { said = model.translate(prefix(variant, c), c.text, SUFFIX, never); } catch (const std::exception& e) { error = e.what(); }
            long ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
            out << "{\"kind\":\"translation\",\"variant\":\"" << variant << "\",\"id\":" << json(c.id) << ",\"from\":" << json(c.from) << ",\"to\":" << json(c.to)
                << ",\"previous\":" << json(c.previous) << ",\"text\":" << json(c.text) << ",\"output\":" << json(said) << ",\"error\":" << json(error) << ",\"ms\":" << ms << "}\n";
            out.flush();
            std::cerr << variant << " " << c.id << " " << ms << " ms" << (error.empty() ? "" : " ERROR " + error) << "\n";
        }
    }
    return 0;
}
