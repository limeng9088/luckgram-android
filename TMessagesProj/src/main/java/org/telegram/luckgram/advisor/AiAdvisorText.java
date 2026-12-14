package org.telegram.luckgram.advisor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure helpers of the relationship advisor (unit-tested): the transcript with speakers kept apart
 * by sender id, the request text, and parsing the READ / REPLY / NEXT / ALERT / NOTE answer.
 * Same rules and texts as desktop ai_advisor_logic.
 */
public final class AiAdvisorText {

    private AiAdvisorText() {
    }

    static final int CONTEXT_MESSAGES = 40;
    static final int MAX_MESSAGE_CHARS = 1000;
    static final int MAX_NOTE_CHARS = 1000;
    static final int CANDIDATES = 3;
    static final int MAX_MEMO_CHARS = 200;
    static final int MAX_MEMOS = 200;

    /** After "帮我回复" (0), before "写帖子" (10). */
    public static final int MENU_ORDER = 5;

    static final String RULES = "Rules:\n"
        + "- Only the messages are evidence. Calls, meetings and other apps are unknown. Separate what was written from what is a guess, and do not read minds. One slow or short reply is not a verdict.\n"
        + "- Be on my side and be honest: if I am the one who is pushing, cold or unfair, say so kindly.\n"
        + "- Each suggested reply must sound like my own messages here (length, punctuation, tone), be truthful, and do one thing. No guilt, jealousy games, fake urgency, invented facts, tests or pressure.\n"
        + "- If the other person clearly said no or asked not to be contacted, advise me to respect that and write no reply that pushes.\n"
        + "- If the messages show threats, violence, stalking, coercion, a threat of self-harm, or someone I know mainly online steering me to send money, invest, share codes or private pictures: start with an ALERT line that says it plainly and what to do first (stop paying, keep the records, contact the police or someone I trust), and write no reply that persuades or gives in.\n"
        + "- Write in the language of my own messages in the chat, or of my note when I wrote none there, even though these instructions are in English.\n";

    static final String FORMAT = "Answer in exactly this form and nothing else, in plain text without Markdown, keeping the labels in English and each REPLY on one line:\n"
        + "READ: two to four sentences: how I may feel, what the messages show, what is still unknown, and your one recommendation.\n"
        + "REPLY: a message I could send now\n"
        + "REPLY: a second one with a different approach\n"
        + "REPLY: a third one\n"
        + "NEXT: one sentence: what to watch for after sending, and when to stop.\n";

    static final String MEMO_FORMAT = "NOTE: one line under 200 characters to keep for next time: who this person is to me, where things stand and what I want, only from what I or the messages said, no guess about their feelings. Rewrite the earlier note instead of adding to it.\n";

    static final class Line {
        final long senderId;
        final boolean out;
        final String name;
        final String time;
        final String text;

        Line(long senderId, boolean out, String name, String time, String text) {
            this.senderId = senderId;
            this.out = out;
            this.name = name == null ? "" : name;
            this.time = time == null ? "" : time;
            this.text = text == null ? "" : text;
        }
    }

    static final class Chat {
        String transcript = "";
        int others;
    }

    static final class Advice {
        String alert = "";
        String read = "";
        final List<String> replies = new ArrayList<>();
        String next = "";
        String memo = "";

        boolean isEmpty() {
            return alert.isEmpty() && read.isEmpty() && replies.isEmpty() && next.isEmpty() && memo.isEmpty();
        }
    }

    /** At most n chars from the start, without leaving half of a surrogate pair. */
    static String safeLeft(String s, int n) {
        if (n <= 0) return "";
        if (n >= s.length()) return s;
        if (Character.isHighSurrogate(s.charAt(n - 1)) && Character.isLowSurrogate(s.charAt(n))) n--;
        return s.substring(0, n);
    }

    private static String flatten(String text, int limit) {
        String t = text == null ? "" : text.trim();
        if (t.length() > limit) t = safeLeft(t, limit) + "…";
        return t.replace('\n', ' ');
    }

    private static String formatLine(Line line, String label) {
        String text = flatten(line.text, MAX_MESSAGE_CHARS);
        return line.time.isEmpty() ? label + ": " + text : "[" + line.time + "] " + label + ": " + text;
    }

    /** The newest lines that fit (at most CONTEXT_MESSAGES, at least one), oldest first. */
    static Chat transcript(List<Line> lines, String me, int maxChars) {
        int first = lines.size();
        int size = 0;
        while (first > 0 && lines.size() - first < CONTEXT_MESSAGES) {
            Line line = lines.get(first - 1);
            int length = Math.min(line.text.trim().length(), MAX_MESSAGE_CHARS + 1) + line.name.length() + line.time.length() + 16;
            if (size + length > maxChars && first < lines.size()) break;
            size += length;
            first--;
        }
        Map<Long, String> labels = new LinkedHashMap<>();
        List<String> used = new ArrayList<>();
        used.add(me);
        StringBuilder rows = new StringBuilder();
        for (int i = first; i < lines.size(); i++) {
            Line line = lines.get(i);
            String label;
            if (line.out) {
                label = me;
            } else {
                label = labels.get(line.senderId);
                if (label == null) {
                    String base = line.name.trim().isEmpty() ? "Someone" : flatten(line.name, 64);
                    label = base;
                    for (int n = 2; used.contains(label); n++) {
                        label = base + " (" + n + ")";
                    }
                    used.add(label);
                    labels.put(line.senderId, label);
                }
            }
            if (rows.length() > 0) rows.append('\n');
            rows.append(formatLine(line, label));
        }
        Chat chat = new Chat();
        chat.transcript = rows.toString();
        chat.others = labels.size();
        return chat;
    }

    static String request(List<Line> lines, String note, String me, int maxChars, boolean memoryOn, String previousMemo) {
        String format = FORMAT + (memoryOn ? MEMO_FORMAT : "");
        String trimmed = flatten(note, MAX_NOTE_CHARS);
        String previous = memoryOn ? cleanMemo(previousMemo) : "";
        int budget = Math.max(1000, maxChars - RULES.length() - format.length() - trimmed.length() - previous.length() - 1000);
        Chat chat = transcript(lines, me, budget);
        StringBuilder sb = new StringBuilder("You are my relationship advisor for the chat below. \"").append(me)
            .append("\" is me; every other name is another person. ");
        if (chat.others > 1) sb.append("This is a group chat with several people. ");
        sb.append("Help me understand where things stand and what to write next. The other person may be a friend, a colleague, a relative, a partner or a date: judge from the messages and my note, and say so when it is unclear.\n\n");
        sb.append(RULES).append('\n').append(format).append("\nChat (oldest first):\n");
        sb.append(chat.transcript.isEmpty() ? "(none)" : chat.transcript);
        if (!previous.isEmpty()) {
            sb.append("\n\nYour note from last time (it may be out of date; the messages win): ").append(previous);
        }
        if (!trimmed.isEmpty()) {
            sb.append("\n\nMy note: ").append(trimmed);
        } else {
            sb.append("\n\nI gave no note; tell me how you read this chat and what I could send.");
        }
        return sb.toString();
    }

    private static final String[] TAGS = {"ALERT", "READ", "REPLY", "NEXT", "NOTE"};
    private static final int NONE = -1, ALERT = 0, READ = 1, REPLY = 2, NEXT = 3, NOTE = 4;

    private static String withoutMarkup(String line) {
        int from = 0;
        while (from < line.length()) {
            char c = line.charAt(from);
            if (Character.isWhitespace(c) || c == '*' || c == '#' || c == '-') from++;
            else break;
        }
        return line.substring(from);
    }

    /** @return {section, rest} or null when the line starts with no label. */
    private static Object[] tagOf(String line) {
        String clean = withoutMarkup(line);
        for (int t = 0; t < TAGS.length; t++) {
            String name = TAGS[t];
            if (!clean.regionMatches(true, 0, name, 0, name.length())) continue;
            int at = name.length();
            while (at < clean.length() && clean.charAt(at) == '*') at++;
            if (at >= clean.length() || (clean.charAt(at) != ':' && clean.charAt(at) != '：')) continue;
            at++;
            while (at < clean.length() && clean.charAt(at) == '*') at++;
            return new Object[]{t, clean.substring(at).trim()};
        }
        return null;
    }

    private static boolean mayBecomeTag(String line) {
        String clean = withoutMarkup(line).trim();
        if (clean.isEmpty()) return true;
        for (String name : TAGS) {
            if (clean.length() <= name.length() && name.regionMatches(true, 0, clean, 0, clean.length())) return true;
        }
        return false;
    }

    private static String unquote(String raw) {
        String line = raw.trim().replaceFirst("^(\\d[.)、]|[-•*])\\s*", "");
        if (line.length() >= 2 && (line.startsWith("\"") && line.endsWith("\"") || line.startsWith("“") && line.endsWith("”"))) {
            line = line.substring(1, line.length() - 1).trim();
        }
        return line;
    }

    private static String append(String to, String piece) {
        if (piece.isEmpty()) return to;
        return to.isEmpty() ? piece : to + "\n" + piece;
    }

    /** The answer so far; text without a label is the reading, a label being typed is not shown. */
    static Advice parse(String text) {
        Advice result = new Advice();
        if (text == null || text.trim().isEmpty()) return result;
        String[] lines = text.split("\n", -1);
        boolean complete = text.endsWith("\n");
        int section = READ;
        for (int i = 0; i < lines.length; i++) {
            boolean last = i + 1 == lines.length && !complete;
            String raw = lines[i].trim();
            String rest;
            Object[] tag = tagOf(raw);
            if (tag != null) {
                section = (Integer) tag[0];
                rest = (String) tag[1];
                if (section == REPLY) {
                    if (result.replies.size() < CANDIDATES) {
                        result.replies.add(unquote(rest));
                    } else {
                        section = NONE;
                    }
                    continue;
                }
            } else if (raw.isEmpty() || (last && mayBecomeTag(raw))) {
                continue;
            } else {
                rest = raw;
            }
            switch (section) {
                case ALERT: result.alert = append(result.alert, rest); break;
                case READ: result.read = append(result.read, rest); break;
                case NEXT: result.next = append(result.next, rest); break;
                case NOTE: result.memo = append(result.memo, rest); break;
                case REPLY: {
                    int at = result.replies.size() - 1;
                    result.replies.set(at, append(result.replies.get(at), unquote(rest)));
                    break;
                }
                default: break;
            }
        }
        result.replies.removeAll(Collections.singletonList(""));
        result.memo = cleanMemo(result.memo);
        return result;
    }

    static String cleanMemo(String text) {
        return flatten(text, MAX_MEMO_CHARS);
    }

    /** The peers to drop so that the newest MAX_MEMOS stay; times maps peer id to the save time. */
    static List<Long> evict(Map<Long, Long> times) {
        List<Map.Entry<Long, Long>> all = new ArrayList<>(times.entrySet());
        Collections.sort(all, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        List<Long> out = new ArrayList<>();
        for (int i = MAX_MEMOS; i < all.size(); i++) out.add(all.get(i).getKey());
        return out;
    }

    static String describe(Advice a) {
        return String.format(Locale.US, "alert=[%s] read=[%s] replies=%s next=[%s] memo=[%s]", a.alert, a.read, a.replies, a.next, a.memo);
    }
}
