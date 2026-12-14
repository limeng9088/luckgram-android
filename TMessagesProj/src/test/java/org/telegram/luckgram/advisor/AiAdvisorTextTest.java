package org.telegram.luckgram.advisor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Same cases as desktop ai_advisor_logic_tests. */
public class AiAdvisorTextTest {

    private static AiAdvisorText.Line in(long id, String name, String text) {
        return new AiAdvisorText.Line(id, false, name, "", text);
    }

    private static AiAdvisorText.Line out(String text) {
        return new AiAdvisorText.Line(1, true, "ignored", "", text);
    }

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    @Test
    public void transcriptLocksSpeakersBySenderId() {
        AiAdvisorText.Chat chat = AiAdvisorText.transcript(Arrays.asList(
            in(5, "Sam", "hi"), out("hello"), in(6, "Sam", "me too"), in(5, "Sam", "again"), in(7, "Me", "not you"), in(8, "", "no name")), "Me", 60000);
        assertEquals("Sam: hi\nMe: hello\nSam (2): me too\nSam: again\nMe (2): not you\nSomeone: no name", chat.transcript);
        assertEquals(4, chat.others);
    }

    @Test
    public void transcriptTimeAndLongLines() {
        AiAdvisorText.Chat withTime = AiAdvisorText.transcript(
            Collections.singletonList(new AiAdvisorText.Line(5, false, "Bob", "12-09 01:12", "a\nb")), "Me", 60000);
        assertEquals("[12-09 01:12] Bob: a b", withTime.transcript);
        assertEquals(1, withTime.others);

        AiAdvisorText.Chat cut = AiAdvisorText.transcript(
            Collections.singletonList(out(repeat('z', AiAdvisorText.MAX_MESSAGE_CHARS + 50))), "Me", 60000);
        assertEquals(4 + AiAdvisorText.MAX_MESSAGE_CHARS + 1, cut.transcript.length());
        assertTrue(cut.transcript.endsWith("…"));
        assertEquals(0, cut.others);
    }

    @Test
    public void transcriptKeepsTheNewestMessages() {
        List<AiAdvisorText.Line> lines = new ArrayList<>();
        for (int i = 0; i < AiAdvisorText.CONTEXT_MESSAGES + 10; i++) lines.add(in(5, "Bob", "m" + i));
        String[] rows = AiAdvisorText.transcript(lines, "Me", 60000).transcript.split("\n");
        assertEquals(AiAdvisorText.CONTEXT_MESSAGES, rows.length);
        assertEquals("Bob: m10", rows[0]);
        assertEquals("Bob: m49", rows[rows.length - 1]);

        String[] few = AiAdvisorText.transcript(lines, "Me", 70).transcript.split("\n");
        assertTrue(few.length < AiAdvisorText.CONTEXT_MESSAGES);
        assertEquals("Bob: m49", few[few.length - 1]);

        assertEquals("Bob: m49", AiAdvisorText.transcript(lines, "Me", 1).transcript);
        assertTrue(AiAdvisorText.transcript(new ArrayList<>(), "Me", 60000).transcript.isEmpty());
    }

    @Test
    public void requestWithAndWithoutNote() {
        String withNote = AiAdvisorText.request(Arrays.asList(in(5, "Alice", "周六有空吗"), out("有")), "  我想约她看展 ", "我", 60000, false, "");
        assertTrue(withNote.startsWith("You are my relationship advisor"));
        assertTrue(withNote.contains("\"我\" is me"));
        assertTrue(withNote.contains("Alice: 周六有空吗\n我: 有"));
        assertTrue(withNote.contains("READ:"));
        assertTrue(withNote.contains("ALERT"));
        assertFalse(withNote.contains("group chat"));
        assertTrue(withNote.endsWith("My note: 我想约她看展"));

        String noNote = AiAdvisorText.request(new ArrayList<>(), " \n ", "Me", 60000, false, null);
        assertTrue(noNote.contains("Chat (oldest first):\n(none)"));
        assertTrue(noNote.endsWith("what I could send."));

        String group = AiAdvisorText.request(Arrays.asList(in(5, "A", "x"), in(6, "B", "y")), "", "Me", 60000, false, "");
        assertTrue(group.contains("This is a group chat"));
    }

    @Test
    public void requestStaysWithinTheInputLimit() {
        List<AiAdvisorText.Line> lines = new ArrayList<>();
        for (int i = 0; i < AiAdvisorText.CONTEXT_MESSAGES; i++) lines.add(in(5, "Bob", repeat('z', AiAdvisorText.MAX_MESSAGE_CHARS)));
        String request = AiAdvisorText.request(lines, repeat('n', AiAdvisorText.MAX_NOTE_CHARS * 3), "Me", 8000, false, "");
        assertTrue(request.length() <= 8000);
        assertTrue(request.contains("Bob: zzz"));
    }

    @Test
    public void memoryInRequestOnlyWhenOn() {
        List<AiAdvisorText.Line> lines = Collections.singletonList(in(5, "Alice", "hi"));
        String off = AiAdvisorText.request(lines, "", "Me", 60000, false, "old note");
        assertFalse(off.contains("NOTE:"));
        assertFalse(off.contains("old note"));

        String first = AiAdvisorText.request(lines, "", "Me", 60000, true, "");
        assertTrue(first.contains("NOTE: one line under 200 characters"));
        assertFalse(first.contains("Your note from last time"));

        String again = AiAdvisorText.request(lines, "想约她", "Me", 60000, true, " 大学同学，\n上周吵过一次 ");
        assertTrue(again.contains("the messages win): 大学同学， 上周吵过一次\n\nMy note: 想约她"));
    }

    @Test
    public void parseFullAnswer() {
        AiAdvisorText.Advice a = AiAdvisorText.parse("READ: 你有点悬着。\n他三周没有主动约。\n"
            + "REPLY: 1. \"周六一起吃饭吗\"\nREPLY: “等你忙完再约”\nREPLY: 最近还好吗\nREPLY: 第四条不要\nNEXT: 看他会不会给具体时间。\n");
        assertEquals("", a.alert);
        assertEquals("你有点悬着。\n他三周没有主动约。", a.read);
        assertEquals(Arrays.asList("周六一起吃饭吗", "等你忙完再约", "最近还好吗"), a.replies);
        assertEquals("看他会不会给具体时间。", a.next);
        assertEquals("", a.memo);
    }

    @Test
    public void parseMarkupCaseAndFullWidthColon() {
        AiAdvisorText.Advice a = AiAdvisorText.parse("**Alert:** 先别转账。\n## read： 这像投资骗局。\n- Reply: 我不参与投资了\nnext:保存聊天记录并报警。");
        assertEquals("先别转账。", a.alert);
        assertEquals("这像投资骗局。", a.read);
        assertEquals(Collections.singletonList("我不参与投资了"), a.replies);
        assertEquals("保存聊天记录并报警。", a.next);
    }

    @Test
    public void parsePartialStream() {
        assertTrue(AiAdvisorText.parse("").isEmpty());
        assertTrue(AiAdvisorText.parse(null).isEmpty());
        assertTrue(AiAdvisorText.parse("RE").isEmpty());
        assertEquals("先", AiAdvisorText.parse("READ: 先").read);

        AiAdvisorText.Advice beforeTag = AiAdvisorText.parse("READ: 一句话。\nREP");
        assertEquals("一句话。", beforeTag.read);
        assertTrue(beforeTag.replies.isEmpty());

        assertTrue(AiAdvisorText.parse("READ: 一句话。\nREPLY:").replies.isEmpty());
        assertEquals(Arrays.asList("好的", "那周"), AiAdvisorText.parse("READ: 一句话。\nREPLY: 好的\nREPLY: 那周").replies);
    }

    @Test
    public void parseUntaggedTextIsTheReading() {
        AiAdvisorText.Advice a = AiAdvisorText.parse("我看不出你们的关系。\n能多说一点吗？\n");
        assertEquals("我看不出你们的关系。\n能多说一点吗？", a.read);
        assertTrue(a.replies.isEmpty());
        assertEquals("", a.next);
        assertEquals("ok\nReplying late is fine", AiAdvisorText.parse("READ: ok\nReplying late is fine\n").read);
    }

    @Test
    public void parseMemo() {
        AiAdvisorText.Advice a = AiAdvisorText.parse("READ: ok\nREPLY: 好\nNEXT: 等\nNOTE: 大学同学，\n想修复关系\n");
        assertEquals("等", a.next);
        assertEquals("大学同学， 想修复关系", a.memo);
        assertEquals("", AiAdvisorText.parse("READ: ok\nNO").memo);
        assertEquals(AiAdvisorText.MAX_MEMO_CHARS + 1,
            AiAdvisorText.parse("NOTE: " + repeat('m', AiAdvisorText.MAX_MEMO_CHARS + 30) + "\n").memo.length());
    }

    @Test
    public void safeLeftKeepsSurrogatePairsWhole() {
        assertEquals("a", AiAdvisorText.safeLeft("a😀b", 2));
        assertEquals("a😀", AiAdvisorText.safeLeft("a😀b", 3));
        assertEquals("", AiAdvisorText.safeLeft("abc", 0));
        assertEquals("abc", AiAdvisorText.safeLeft("abc", 9));
    }

    @Test
    public void evictDropsTheOldestBeyondTheLimit() {
        Map<Long, Long> times = new HashMap<>();
        for (long i = 1; i <= AiAdvisorText.MAX_MEMOS + 5; i++) times.put(i, i);
        List<Long> drop = AiAdvisorText.evict(times);
        Collections.sort(drop);
        assertEquals(Arrays.asList(1L, 2L, 3L, 4L, 5L), drop);
        assertTrue(AiAdvisorText.evict(new HashMap<>()).isEmpty());
    }

    @Test
    public void menuOrderBetweenReplyAndPost() {
        assertTrue(AiAdvisorText.MENU_ORDER > 0);
        assertTrue(AiAdvisorText.MENU_ORDER < 10);
    }
}
