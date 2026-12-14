package org.telegram.luckgram.advisor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Same cases as desktop ai_advisor_logic_tests; the skill is read from the app's assets on disk. */
public class AiAdvisorTextTest {

    private static final String CONFLICT = "references/knowledge/07-沟通冲突与修复.md";
    private static final String MEMORY = "references/practical/长期记忆与关系档案.md";

    private static File assets() {
        // The repository root (CI) or the module folder (Gradle).
        for (String root : new String[]{"TMessagesProj/src/main/assets/goutoujunshi", "src/main/assets/goutoujunshi"}) {
            File dir = new File(root);
            if (dir.isDirectory()) return dir;
        }
        throw new IllegalStateException("goutoujunshi assets not found from " + new File("").getAbsolutePath());
    }

    private static final AiAdvisorText.Skill SKILL = AiAdvisorText.Skill.load(new AiAdvisorText.Skill.Source() {
        @Override
        public String read(String path) {
            try {
                File file = new File(assets(), path);
                return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : null;
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        public List<String> list(String folder) {
            String[] names = new File(assets(), folder).list();
            return names == null ? new ArrayList<>() : Arrays.asList(names);
        }
    });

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

    private static String route(List<AiAdvisorText.Line> lines, String note, String me, int limit, AiAdvisorText.Background background) {
        return AiAdvisorText.routeRequest(SKILL, lines, note, me, limit, background);
    }

    private static String request(List<AiAdvisorText.Line> lines, String note, String me, int limit, AiAdvisorText.Background background, List<String> references) {
        return AiAdvisorText.request(SKILL, lines, note, me, limit, background, references);
    }

    private static List<AiAdvisorText.Line> none() {
        return new ArrayList<>();
    }

    private static AiAdvisorText.Learned stage(String stage) {
        AiAdvisorText.Learned learned = new AiAdvisorText.Learned();
        learned.stage = stage;
        return learned;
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
        assertTrue(AiAdvisorText.transcript(none(), "Me", 60000).transcript.isEmpty());
    }

    @Test
    public void skillIsBundledWhole() {
        String skill = SKILL.instructions();
        assertTrue(skill.startsWith("# 狗头军师"));
        assertTrue(skill.contains("## 每次分析"));
        assertTrue(skill.contains("## 按需加载"));
        assertTrue(skill.contains("## 安全边界"));
        List<String> paths = SKILL.paths();
        assertTrue(paths.size() >= 40);
        for (String path : paths) {
            assertTrue(path, path.startsWith("references/"));
            assertTrue(path, SKILL.text(path).length() > 200);
        }
        assertTrue(paths.contains(CONFLICT));
        assertTrue(paths.contains(AiAdvisorText.MEMORY_REFERENCE));
        assertTrue(SKILL.text("references/nothing.md").isEmpty());
        assertTrue(SKILL.license().startsWith("MIT License"));
        assertTrue(SKILL.license().contains("Copyright (c)"));
        assertTrue(SKILL.license().contains("Permission is hereby granted"));
    }

    @Test
    public void skillFrontMatterAndOrder() {
        assertEquals("# T\n\ntext", AiAdvisorText.Skill.body("---\nname: x\ndescription: y\n---\n\n# T\r\n\r\ntext\n"));
        assertEquals("no front matter", AiAdvisorText.Skill.body("\nno front matter\n"));
        // knowledge before practical, each sorted by code point like the desktop bundle
        List<String> paths = SKILL.paths();
        assertEquals("references/knowledge/01-证据分级与内容边界.md", paths.get(0));
        int practical = paths.indexOf("references/practical/00-导读与使用分级.md");
        assertTrue(practical > 0);
        assertEquals("references/practical/ChatLab聊天记录分析适配.md", paths.get(practical + 1));
        for (int i = 1; i < paths.size(); i++) {
            if (i == practical) continue;
            assertTrue(AiAdvisorText.Skill.compareCodePoints(paths.get(i - 1), paths.get(i)) < 0);
        }
    }

    @Test
    public void routeRequestAndAnswer() {
        List<AiAdvisorText.Line> lines = Arrays.asList(in(5, "Alice", "周六有空吗"), out("有"));
        String request = route(lines, " 想约她 ", "我", 60000, new AiAdvisorText.Background());
        assertTrue(request.contains(SKILL.instructions()));
        assertTrue(request.contains("references/practical/实战话术编排器：从一句回复到后续分支.md"));
        assertTrue(request.contains("Alice: 周六有空吗\n我: 有"));
        assertTrue(request.contains("用户备注 =====\n想约她"));
        assertTrue(request.contains("{\"files\""));
        assertFalse(request.contains("%1"));
        assertFalse(request.contains("多人群聊"));
        // Only the list of files, not their texts.
        assertFalse(request.contains(SKILL.text(CONFLICT)));

        List<String> files = AiAdvisorText.parseRoute(SKILL,
            "```json\n{\"files\": [\"references/knowledge/07-沟通冲突与修复.md\", "
                + "\"03-依恋理论与情绪调节.md\", \"references/knowledge/07-沟通冲突与修复.md\", "
                + "\"references/secret.md\", \"\", "
                + "\"references/practical/长期记忆与关系档案.md\", "
                + "\"references/knowledge/04-MBTI人格与匹配.md\", "
                + "\"references/knowledge/09-在线约会与数字关系.md\"]}\n```");
        assertEquals(Arrays.asList(
            "references/knowledge/07-沟通冲突与修复.md",
            "references/knowledge/03-依恋理论与情绪调节.md",
            "references/knowledge/04-MBTI人格与匹配.md"), files);
        assertTrue(AiAdvisorText.parseRoute(SKILL, "不知道").isEmpty());
        assertTrue(AiAdvisorText.parseRoute(SKILL, "{\"files\": \"x\"}").isEmpty());
    }

    @Test
    public void requestCarriesTheSkillAndReferences() {
        List<AiAdvisorText.Line> lines = Arrays.asList(in(5, "Alice", "周六有空吗"), out("有"));
        String request = request(lines, "  我想约她看展 ", "我", 60000, new AiAdvisorText.Background(),
            Arrays.asList(CONFLICT, "references/unknown.md"));
        assertTrue(request.startsWith("下面是开源技能「狗头军师」的完整说明"));
        assertTrue(request.contains(SKILL.instructions()));
        assertTrue(request.contains(SKILL.text(CONFLICT)));
        assertTrue(request.contains(SKILL.text(MEMORY)));
        assertFalse(request.contains("references/unknown.md"));
        assertTrue(request.contains("用户是「我」"));
        assertTrue(request.contains("Alice: 周六有空吗\n我: 有"));
        assertTrue(request.contains("\"replies\""));
        assertTrue(request.contains("\"portrait\""));
        assertTrue(request.contains("用户自述：（空）"));
        assertTrue(request.contains("还没有同意保存"));
        assertFalse(request.contains("多人群聊"));
        assertFalse(request.contains("%1"));
        assertFalse(request.contains("%2"));
        assertTrue(request.endsWith("用户备注 =====\n我想约她看展"));

        String empty = request(none(), " \n ", "Me", 60000, new AiAdvisorText.Background(), null);
        assertTrue(empty.contains("聊天记录（从旧到新）=====\n（没有消息）"));
        assertTrue(empty.endsWith("（没有写）"));

        String group = request(Arrays.asList(in(5, "A", "x"), in(6, "B", "y")), "", "Me", 60000, new AiAdvisorText.Background(), null);
        assertTrue(group.contains("这是多人群聊"));
    }

    @Test
    public void requestCarriesTheProfile() {
        AiAdvisorText.Background background = new AiAdvisorText.Background();
        background.me = "  INFJ，慢热  ";
        background.them = "同事，认识半年";
        background.learned.stage = "暧昧";
        background.learned.events.add(new AiAdvisorText.Event("12-01", "一起看了展"));
        background.learned.hypotheses.add(new AiAdvisorText.Hypothesis("回复慢但会兑现", "中", "两次都按时到"));
        background.saved = true;
        String request = request(none(), "", "我", 60000, background, null);
        assertTrue(request.contains("用户自述：INFJ，慢热\n"));
        assertTrue(request.contains("用户对对象的补充：同事，认识半年\n"));
        assertTrue(request.contains(
            "已记录的画像：\n阶段：暧昧\n事件：12-01 一起看了展\n"
                + "暂定判断：回复慢但会兑现（把握：中） 依据：两次都按时到"));
        assertTrue(request.contains("用户已同意在本机保存档案"));
        assertTrue(route(none(), "", "我", 60000, background).contains("用户自述：INFJ，慢热\n"));
    }

    @Test
    public void requestStaysWithinTheInputLimit() {
        List<AiAdvisorText.Line> lines = new ArrayList<>();
        for (int i = 0; i < AiAdvisorText.CONTEXT_MESSAGES; i++) lines.add(in(5, "Bob", repeat('z', AiAdvisorText.MAX_MESSAGE_CHARS)));
        String note = repeat('n', AiAdvisorText.MAX_NOTE_CHARS * 3);
        AiAdvisorText.Background background = new AiAdvisorText.Background();
        background.me = repeat('p', AiAdvisorText.MAX_PROFILE_CHARS * 2);
        List<String> references = Arrays.asList(
            "references/knowledge/19-核心书单与论文索引.md",
            "references/knowledge/20-经典社交体系的机制、证据与风险边界.md",
            "references/practical/提升表达逻辑性：从混乱到清晰的实用指南.md");
        for (int limit : new int[]{14000, 20000, 60000}) {
            String request = request(lines, note, "Me", limit, background, references);
            assertTrue(request.length() <= limit);
            assertTrue(request.contains(SKILL.instructions()));
            assertTrue(request.contains("Bob: zzz"));
            assertTrue(route(lines, note, "Me", limit, background).length() <= limit);
        }
        String all = request(lines, note, "Me", 60000, background, references);
        for (String path : references) {
            assertTrue(path, all.contains(SKILL.text(path)));
        }
        // A small limit drops references, never the skill.
        String small = request(lines, note, "Me", 14000, background, references);
        assertFalse(small.contains(SKILL.text(references.get(2))));
    }

    @Test
    public void parseFullAnswer() {
        AiAdvisorText.Advice advice = AiAdvisorText.parse(
            "{\"alert\":\"\",\"feeling\":\"拿不准很正常。\\n先别急。\","
                + "\"facts\":[\"你提了周六看展\",\"对方说这周忙\"],"
                + "\"guesses\":[\"可能确实忙\"],\"unknowns\":[],"
                + "\"judgment\":\"投入大致对等。\",\"pick\":\"先接住，不追问时间。\","
                + "\"reasons\":[\"不施压\",\"留余地\",\"三\",\"四\",\"五\"],"
                + "\"replies\":[{\"tag\":\"稳健\",\"text\":\"好，那你先忙\",\"when\":\"现在\","
                + "\"cost\":\"主动权在对方\",\"next\":\"积极就约下周\"},"
                + "\"等你忙完再约\",{\"text\":\"  \"},{\"text\":\"三\"},{\"text\":\"四\"}],"
                + "\"action\":\"发第一条\",\"window\":\"下周仍不给时间就先停。\","
                + "\"signal\":\"对方主动提时间\",\"questions\":[\"你们见过几次\"],"
                + "\"portrait\":{\"stage\":\"暧昧\",\"events\":[{\"date\":\"12-01\",\"text\":\"提了看展\"}],"
                + "\"hypotheses\":[{\"text\":\"慢热\",\"confidence\":\"低\",\"evidence\":\"回复短\"}]},"
                + "\"change\":\"阶段记为暧昧\"}");
        AiAdvisorText.Advice expected = new AiAdvisorText.Advice();
        expected.feeling = "拿不准很正常。 先别急。";
        expected.facts = Arrays.asList("你提了周六看展", "对方说这周忙");
        expected.guesses = Collections.singletonList("可能确实忙");
        expected.judgment = "投入大致对等。";
        expected.pick = "先接住，不追问时间。";
        expected.reasons = Arrays.asList("不施压", "留余地", "三", "四");
        expected.replies = Arrays.asList(
            new AiAdvisorText.Reply("稳健", "好，那你先忙", "现在", "主动权在对方", "积极就约下周"),
            new AiAdvisorText.Reply("", "等你忙完再约", "", "", ""),
            new AiAdvisorText.Reply("", "三", "", "", ""));
        expected.action = "发第一条";
        expected.window = "下周仍不给时间就先停。";
        expected.signal = "对方主动提时间";
        expected.questions = Collections.singletonList("你们见过几次");
        expected.hasLearned = true;
        expected.learned.stage = "暧昧";
        expected.learned.events.add(new AiAdvisorText.Event("12-01", "提了看展"));
        expected.learned.hypotheses.add(new AiAdvisorText.Hypothesis("慢热", "低", "回复短"));
        expected.change = "阶段记为暧昧";
        assertEquals(AiAdvisorText.describe(expected), AiAdvisorText.describe(advice));
        assertEquals(expected, advice);
        assertFalse(advice.isEmpty());
    }

    @Test
    public void parseFencedAnswerAndAlert() {
        AiAdvisorText.Advice advice = AiAdvisorText.parse(
            "好的，这是分析：\n```json\n{\"alert\": \"这像投资骗局，先别转账。\", "
                + "\"pick\": \"先停\", \"replies\": []}\n```\n");
        assertEquals("这像投资骗局，先别转账。", advice.alert);
        assertEquals("先停", advice.pick);
        assertTrue(advice.replies.isEmpty());
        assertFalse(advice.hasLearned);
    }

    @Test
    public void parseOtherTextIsTheAdvice() {
        AiAdvisorText.Advice advice = AiAdvisorText.parse("  我觉得可以先等等。 ");
        assertEquals("我觉得可以先等等。", advice.pick);
        assertTrue(advice.replies.isEmpty());
        assertEquals(new AiAdvisorText.Advice(), AiAdvisorText.parse(""));
        assertTrue(AiAdvisorText.parse("").isEmpty());
        assertEquals("{broken", AiAdvisorText.parse("{broken").pick);
        // Values of the wrong type are dropped, not converted.
        AiAdvisorText.Advice typed = AiAdvisorText.parse("{\"pick\": 5, \"facts\": \"一条\", \"replies\": \"x\", \"portrait\": []}");
        assertEquals("", typed.pick);
        assertEquals(Collections.singletonList("一条"), typed.facts);
        assertTrue(typed.replies.isEmpty());
        assertFalse(typed.hasLearned);
    }

    @Test
    public void learnedIsBounded() {
        AiAdvisorText.Learned learned = stage(repeat('s', AiAdvisorText.MAX_ITEM_CHARS * 2));
        for (int i = 0; i < AiAdvisorText.MAX_EVENTS + 5; i++) {
            learned.events.add(new AiAdvisorText.Event("12-01", "e" + i));
        }
        learned.events.add(new AiAdvisorText.Event("12-02", "   "));
        for (int i = 0; i < AiAdvisorText.MAX_HYPOTHESES + 3; i++) {
            learned.hypotheses.add(new AiAdvisorText.Hypothesis("h" + i, "中", repeat('v', AiAdvisorText.MAX_ITEM_CHARS * 2)));
        }
        AiAdvisorText.Learned clean = AiAdvisorText.cleanLearned(learned);
        assertEquals(AiAdvisorText.MAX_ITEM_CHARS + 1, clean.stage.length());
        assertEquals(AiAdvisorText.MAX_EVENTS, clean.events.size());
        assertEquals(AiAdvisorText.MAX_HYPOTHESES, clean.hypotheses.size());
        assertEquals(AiAdvisorText.MAX_ITEM_CHARS + 1, clean.hypotheses.get(0).evidence.length());
        assertTrue(AiAdvisorText.cleanLearned(new AiAdvisorText.Learned()).isEmpty());
        assertTrue(AiAdvisorText.learnedText(new AiAdvisorText.Learned()).isEmpty());
    }

    @Test
    public void learnAndUndo() {
        AiAdvisorText.Portrait portrait = new AiAdvisorText.Portrait();
        portrait.peerId = 7;
        AiAdvisorText.Learned first = stage("刚认识");
        AiAdvisorText.learn(portrait, first, "记下阶段");
        assertEquals(first, portrait.learned);
        assertTrue(portrait.canUndo);
        assertEquals("记下阶段", portrait.change);

        // Nothing new: no update, the undo step stays.
        AiAdvisorText.learn(portrait, first, "没变");
        assertEquals("记下阶段", portrait.change);
        assertTrue(portrait.before.isEmpty());

        AiAdvisorText.Learned second = first.copy();
        second.events.add(new AiAdvisorText.Event("12-03", "一起吃饭"));
        AiAdvisorText.learn(portrait, second, "加了一次吃饭");
        assertEquals(second, portrait.learned);
        assertEquals(first, portrait.before);

        AiAdvisorText.undoLearn(portrait);
        assertEquals(first, portrait.learned);
        assertFalse(portrait.canUndo);
        assertTrue(portrait.change.isEmpty());
        AiAdvisorText.undoLearn(portrait);
        assertEquals(first, portrait.learned);
    }

    @Test
    public void bookRoundTrip() {
        AiAdvisorText.Book book = new AiAdvisorText.Book();
        book.me = "INFJ";
        AiAdvisorText.Portrait a = new AiAdvisorText.Portrait();
        a.peerId = 5;
        a.mine = "  同事  ";
        a.date = 100;
        AiAdvisorText.learn(a, stage("暧昧"), "记下阶段");
        AiAdvisorText.putPortrait(book, a);
        AiAdvisorText.Portrait b = new AiAdvisorText.Portrait();
        b.peerId = -1001234567890L;
        b.learned.hypotheses.add(new AiAdvisorText.Hypothesis("慢热", "低", "回复短"));
        b.date = 200;
        AiAdvisorText.putPortrait(book, b);
        assertEquals(2, book.portraits.size());
        assertEquals(-1001234567890L, book.portraits.get(0).peerId);
        assertEquals("同事", AiAdvisorText.findPortrait(book, 5).mine);
        assertTrue(AiAdvisorText.findPortrait(book, 9).isEmpty());
        assertEquals(9, AiAdvisorText.findPortrait(book, 9).peerId);

        AiAdvisorText.Book restored = AiAdvisorText.parseBook(AiAdvisorText.serializeBook(book));
        assertEquals(book, restored);
        assertTrue(AiAdvisorText.findPortrait(restored, 5).canUndo);
        assertFalse(AiAdvisorText.findPortrait(restored, -1001234567890L).canUndo);

        // What comes out of the book is a copy: changing it changes nothing kept.
        AiAdvisorText.Portrait copy = AiAdvisorText.findPortrait(book, 5);
        copy.learned.stage = "changed";
        assertEquals("暧昧", AiAdvisorText.findPortrait(book, 5).learned.stage);

        // An empty portrait removes the entry.
        AiAdvisorText.Portrait gone = AiAdvisorText.findPortrait(book, 5);
        gone.mine = "";
        gone.learned = new AiAdvisorText.Learned();
        AiAdvisorText.putPortrait(book, gone);
        assertEquals(1, book.portraits.size());

        assertEquals(new AiAdvisorText.Book(), AiAdvisorText.parseBook(""));
        assertEquals(new AiAdvisorText.Book(), AiAdvisorText.parseBook(null));
        assertEquals(new AiAdvisorText.Book(), AiAdvisorText.parseBook("not json"));
        assertEquals(new AiAdvisorText.Book(), AiAdvisorText.parseBook("{\"list\":[{\"peer\":\"0\",\"mine\":\"x\"}]}"));
    }

    @Test
    public void bookKeepsTheNewest() {
        AiAdvisorText.Book book = new AiAdvisorText.Book();
        for (int i = 1; i <= AiAdvisorText.MAX_PORTRAITS + 5; i++) {
            AiAdvisorText.Portrait portrait = new AiAdvisorText.Portrait();
            portrait.peerId = i;
            portrait.mine = "x";
            portrait.date = i;
            AiAdvisorText.putPortrait(book, portrait);
        }
        assertEquals(AiAdvisorText.MAX_PORTRAITS, book.portraits.size());
        assertTrue(AiAdvisorText.findPortrait(book, 1).isEmpty());
        assertFalse(AiAdvisorText.findPortrait(book, AiAdvisorText.MAX_PORTRAITS + 5).isEmpty());
    }
}
