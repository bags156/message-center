package io.github.bags156.messagecenter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Prompt, splitting and literal-preservation decisions, without Android dependencies. */
final class QualityPlan {
    static final String SUFFIX="<end_of_turn>\n<start_of_turn>model\n";
    /**
     * TranslateGemma's own prompt, plus (when casual, for what you send) a note that this is a text
     * between friends or family, so it comes out the way people text: tú, not usted; "¿Puedes…?", not
     * "¿Podría…?". What you read stays plain: casual wording was less faithful to slang ("se me fue el
     * avión" became a missed flight). It depends only on the languages and the casual note, so the
     * engine can reuse it from one message to the next.
     */
    static String prefix(String from,String to,boolean casual){String source=Locale.forLanguageTag(from).getDisplayLanguage(Locale.ENGLISH),target=Locale.forLanguageTag(to).getDisplayLanguage(Locale.ENGLISH);
        String hint="";
        // Words keep their ordinary meaning unless clearly slang: "translate slang by what it means" alone
        // turned "Great score man!" into "¡Qué buena suerte!" (and "rain check" into an excuse).
        if(casual){hint="This is a casual text message between friends or family. Translate it the way a native speaker would text it, keeping its tone and how strong it is. Take words at their ordinary meaning unless they're clearly slang (a score in a game or on a test is points, not luck).";
            if("es".equals(to))hint+=" Use Latin American Spanish, with tú, and ustedes for more than one person. When it isn't clear whether someone is a man or a woman, use the masculine form."
                    +" Call a friend man, dude or bro the Latin American way (amigo, hermano), never tío or tía, which only mean uncle and aunt there."
                    +" Never use words only said in Spain, like guay, mola, flipar, petarlo, qué pasada or vosotros.";
            hint+=" Keep every emoji exactly as it is.\n";}
        return "<start_of_turn>user\nYou are a professional "+source+" ("+from+") to "+target+" ("+to+") translator. Your goal is to accurately convey the meaning and nuances of the original "+source+" text while adhering to "+target+" grammar, vocabulary, and cultural sensitivities.\n"
            +hint+"Produce only the "+target+" translation, without any additional explanations or commentary. Please translate the following "+source+" text into "+target+":\n\n\n";}
    /**
     * Small, safe fixes for casual Spanish: one gender form rather than both (agotado/a, agotad@ →
     * agotado), and an opening ¡ or ¿ that was never closed gets its ! or ?.
     */
    /**
     * Texting in Latin American Spanish: "tío"/"tía" said to a friend (Spain's "man", "dude") becomes
     * "amigo"/"amiga", unless the message really is to or about an uncle or aunt.
     */
    static String tidy(String translated,String to,String original,boolean texting){
        String t=tidy(translated,to);
        if(!texting||!"es".equals(to)||t==null)return t;
        // Spain-only words the model still reaches for, swapped for what's said across Latin America.
        t=t.replaceAll("\\b([Qq])u[ée] guay\\b","$1ué genial").replaceAll("\\b([Gg])uays\\b","$1eniales").replaceAll("\\b([Gg])uay\\b","$1enial")
            .replaceAll("\\b([Qq])u[ée] pasada\\b","$1ué increíble").replaceAll("\\b([Ll])[oa] petaste\\b","$1a rompiste");
        if(original!=null&&original.toLowerCase(Locale.ROOT).matches("(?s).*\\b(uncle|unc|aunt|auntie|aunty|t[ií]o|t[ií]a)\\b.*"))return t;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(^|[,¡¿]\\s?)(T|t)(ío|ía)(?=\\s*(?:[,!?.…]|$))",java.util.regex.Pattern.MULTILINE).matcher(t);
        StringBuffer out=new StringBuffer();
        while(m.find())m.appendReplacement(out,java.util.regex.Matcher.quoteReplacement(m.group(1)+(m.group(2).equals("T")?"Amig":"amig")+(m.group(3).equals("ío")?"o":"a")));
        m.appendTail(out);return out.toString();}
    static String tidy(String translated,String to){
        if(!"es".equals(to)||translated==null)return translated;
        // "Consiguí" is always a misspelling of "conseguí" (the model writes it often).
        String t=translated.replaceAll("\\b([Cc])onsigu\u00ed\\b","$1onsegu\u00ed").replaceAll("(?<=\\p{L})o/a(?!\\p{L})","o").replaceAll("(?<=\\p{L})os/as(?!\\p{L})","os").replaceAll("(?<=\\p{L})o\\(a\\)","o")
            .replaceAll("(?<=\\p{L}{2})@(?![\\p{L}\\p{N}._%+-])","o");
        return closed(closed(t,'¡','!'),'¿','?');}
    /** Close each opening mark: a full stop becomes the closing mark, or it goes after the last word. Anything less clear is left alone. */
    private static String closed(String t,char open,char close){StringBuilder out=new StringBuilder(t);
        for(int i=out.length()-1;i>=0;i--){if(out.charAt(i)!=open)continue;int j=i+1;
            while(j<out.length()&&".!?\n¡¿".indexOf(out.charAt(j))<0)j++;
            if(j<out.length()&&out.charAt(j)==close)continue;
            if(j<out.length()&&out.charAt(j)=='.'){out.setCharAt(j,close);continue;}
            if(j<out.length()&&out.charAt(j)!='\n')continue;
            int end=j;while(end>i+1&&!Character.isLetterOrDigit(Character.codePointBefore(out,end))&&"\"»)".indexOf(out.charAt(end-1))<0)end--;
            if(end>i+1)out.insert(end,close);}
        return out.toString();}
    /** Preserve line breaks and split long paragraphs at sentence or word boundaries. */
    static List<String> fragments(String text){return fragments(text,800);}
    static List<String> fragments(String text,String source){return fragments(text,source.equals("zh")||source.equals("ja")||source.equals("ko")?300:800);}
    private static List<String> fragments(String text,int max){List<String> parts=new ArrayList<>();int start=0;
        while(start<text.length()){int line=text.indexOf('\n',start);int end=line<0?text.length():line+1;
            while(end-start>max){int cut=start+max;if(Character.isHighSurrogate(text.charAt(cut-1)))cut--;
                int sentence=-1,space=-1;for(int i=start+1;i<cut;i++){char c=text.charAt(i);if(Character.isWhitespace(c)){space=i+1;if(i>start&&".!?。！？".indexOf(text.charAt(i-1))>=0)sentence=i+1;}}
                if(sentence>start+max/4)cut=sentence;else if(space>start+max/4)cut=space;parts.add(text.substring(start,cut));start=cut;}
            parts.add(text.substring(start,end));start=end;}
        return parts;}
    private static final Pattern LITERALS=Pattern.compile("(?i)https?://[^\\s<>]+|[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}|(?<![\\w])\\d{6,}(?![\\w])|(?<!\\d)\\d{1,2}:\\d{2}(?!\\d)");
    /** Fail rather than silently alter a link, email, verification code, time or emoji. */
    static boolean preserves(String original,String translated){Matcher m=LITERALS.matcher(original);
        while(m.find()){String value=m.group();if(value.regionMatches(true,0,"http",0,4))value=value.replaceAll("[.,!?;]+$","");if(!translated.contains(value))return false;}
        if(!emojiSequences(original).equals(emojiSequences(translated)))return false;
        return !translated.trim().isEmpty()&&!translated.contains("<start_of_turn>")&&!translated.contains("<end_of_turn>");}
    /** Treat joined emoji, flags, modifiers and keycaps as complete sequences. */
    private static Map<String,Integer> emojiSequences(String words){Map<String,Integer> found=new HashMap<>();
        for(int at=0;at<words.length();){int start=at,cp=words.codePointAt(at);at+=Character.charCount(cp);
            if(cp=='#'||cp=='*'||cp>='0'&&cp<='9'){int end=at;if(end<words.length()&&words.codePointAt(end)==0xfe0f)end++;
                if(end>=words.length()||words.codePointAt(end)!=0x20e3)continue;at=end+1;
            }else if(emoji(cp)){
                if(cp>=0x1f1e6&&cp<=0x1f1ff&&at<words.length()){int next=words.codePointAt(at);if(next>=0x1f1e6&&next<=0x1f1ff)at+=Character.charCount(next);}
                at=emojiModifiers(words,at);
                while(at<words.length()&&words.codePointAt(at)==0x200d){int nextAt=at+1;if(nextAt>=words.length()||!emoji(words.codePointAt(nextAt)))break;
                    at=emojiModifiers(words,nextAt+Character.charCount(words.codePointAt(nextAt)));}
            }else continue;
            String sequence=words.substring(start,at);found.put(sequence,found.getOrDefault(sequence,0)+1);
        }return found;}
    private static boolean emoji(int cp){return cp>=0x1f000&&cp<=0x1faff||cp>=0x2600&&cp<=0x27bf;}
    private static int emojiModifiers(String text,int at){while(at<text.length()){int cp=text.codePointAt(at);if(cp==0xfe0e||cp==0xfe0f||cp>=0x1f3fb&&cp<=0x1f3ff||cp>=0xe0020&&cp<=0xe007f)at+=Character.charCount(cp);else break;}return at;}
    private static final Pattern NUMBER=Pattern.compile("(?<![\\p{L}0-9])(?<![0-9][.,])[0-9]+(?:[.,][0-9]+)*");
    private static final Pattern TIME_THERE=Pattern.compile("(?i)[0-9]\\s?[ap]\\.?\\s?m\\.?(?![\\p{L}])|[0-9]:[0-9]{2}|[0-9]\\s?h(?![\\p{L}])");
    /**
     * Numbers the translator changed, put back: "rocket in 20?" came back as "en 2020". When the
     * translation has as many numbers as the original but some aren't the original's, each one that
     * isn't is swapped for the original's missing one, in order. Left alone when a time is involved
     * (7pm can rightly become 19:00 or 19 h), when the counts differ (2 written as dos), or when the
     * same numbers just moved (12/25 as 25/12). 3.5 and 3,5 count as the same number.
     */
    static String keepNumbers(String original,String translated){
        if(TIME_THERE.matcher(original).find()||TIME_THERE.matcher(translated).find())return translated;
        List<String> mine=numbers(original);if(mine.isEmpty())return translated;
        Matcher m=NUMBER.matcher(translated);List<int[]> spots=new ArrayList<>();List<String> theirs=new ArrayList<>();
        while(m.find()){spots.add(new int[]{m.start(),m.end()});theirs.add(m.group());}
        if(theirs.size()!=mine.size())return translated;
        List<String> missing=new ArrayList<>();Map<String,Integer> left=new HashMap<>();for(String t:theirs)left.merge(digits(t),1,Integer::sum);
        for(String n:mine){Integer k=left.get(digits(n));if(k!=null&&k>0)left.put(digits(n),k-1);else missing.add(n);}
        if(missing.isEmpty())return translated;
        Map<String,Integer> wanted=new HashMap<>();for(String n:mine)wanted.merge(digits(n),1,Integer::sum);
        StringBuilder out=new StringBuilder(translated);
        // Which of theirs are extra (not among the original's), in order.
        List<Integer> extra=new ArrayList<>();for(int i=0;i<theirs.size();i++){String d=digits(theirs.get(i));Integer k=wanted.get(d);if(k!=null&&k>0)wanted.put(d,k-1);else extra.add(i);}
        if(extra.size()!=missing.size())return translated;
        for(int j=extra.size()-1;j>=0;j--){int[] s=spots.get(extra.get(j));out.replace(s[0],s[1],missing.get(j));}
        return out.toString();}
    private static List<String> numbers(String words){List<String> found=new ArrayList<>();Matcher m=NUMBER.matcher(words);while(m.find())found.add(m.group());return found;}
    private static String digits(String number){return number.replaceAll("[.,]","");}
    private QualityPlan() {}
}
