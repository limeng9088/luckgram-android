package org.telegram.luckgram;

import static org.telegram.luckgram.LuckgramFeature.Group.*;
import static org.telegram.luckgram.LuckgramFeature.toggle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The Luckgram feature registry. Adding a feature = adding one {@code add(...)} line here; the
 * "Settings → Luckgram Features" page is generated from this list (rows keep the order of the
 * lines inside each group). Keep keys and defaults in sync with iOS
 * (submodules/LuckgramUI/Sources/LuckgramFeatures.swift).
 *
 * <pre>
 * add(toggle("quick_replies", MESSAGES_LANGUAGE, true,
 *         "快捷回复", "Quick replies",
 *         "输入 / 选择常用回复", "Type / to pick a saved reply")
 *     .subpage(QuickRepliesSettingsActivity::new));
 * </pre>
 *
 * A feature that must ask before it is switched on (e.g. a legal notice, #58):
 * <pre>
 * add(toggle("call_recording", MEDIA_CALLS_STORAGE, false, …)
 *     .subpage(CallRecSettingsActivity::new)
 *     .confirmEnable((fragment, done) -&gt; CallRecSettingsActivity.requestEnable(fragment, done)));
 * </pre>
 *
 * Read a switch anywhere with {@code LuckgramSettings.isEnabled("quick_replies")}.
 */
public final class LuckgramFeatures {

    private LuckgramFeatures() {
    }

    public static final String DEBUG_DEMO = "debug_demo";
    /** spec 17 */
    public static final String FREE_TRANSCRIBE = "free_transcribe";
    public static final String DICTATION = "dictation";
    public static final String DICTATION_AI_TIDY = "dictation_ai_tidy";
    /** spec 21 */
    public static final String AI_WRITING = "ai_writing";
    /** spec 20 */
    public static final String AI_REPLY = "ai_reply";
    /** spec 24 */
    public static final String AI_POST = "ai_post";
    /** "狗头军师" in the ✦ menu and its per-chat portraits (same keys as desktop). */
    public static final String AI_ADVISOR = "ai_advisor";
    public static final String AI_ADVISOR_MEMORY = "ai_advisor_memory";
    /** spec 18 */
    public static final String AI_ASSISTANT = "ai_assistant";
    public static final String AI_ASSISTANT_ROW = "ai_assistant_row";
    public static final String ROUND_VIDEO_FROM_GALLERY = "round_video_from_gallery";
    /** spec 19 */
    public static final String AI_SUMMARY = "ai_summary";
    /** spec 22 */
    public static final String AI_AGENTS = "ai_agents";
    /** spec 30 */
    public static final String AI_AGENT_MARKET = "ai_agent_market";
    /** spec 23 */
    public static final String AI_IMAGE = "ai_image";

    private static final ArrayList<LuckgramFeature> ALL = new ArrayList<>();

    private static void add(LuckgramFeature feature) {
        ALL.add(feature);
    }

    static {
        // ---- 账号与隐私 / Accounts & Privacy
        add(toggle(org.telegram.luckgram.unblock.StoreRestrictionsFeature.KEY, ACCOUNT_PRIVACY, false,
            "受限频道", "Store-restricted channels",
            "查看只在商店版 Telegram 中被隐藏的频道和群组；点进去可调整「显示 18+ 内容」",
            "View channels and groups hidden only in store versions of Telegram; tap for the 18+ content setting")
            .subpage(() -> new org.telegram.ui.ThemeActivity(org.telegram.ui.ThemeActivity.THEME_TYPE_BASIC))
            .confirmEnable(org.telegram.luckgram.unblock.StoreRestrictionsFeature::confirmEnable));
        add(toggle(org.telegram.luckgram.backup.LuckgramBackup.FEATURE_KEY, ACCOUNT_PRIVACY, true,
            "账号备份", "Account backup",
            "把账号导出为加密文件，换手机后导入", "Export accounts to an encrypted file and import them on a new phone")
            .subpage(org.telegram.luckgram.backup.LuckgramBackupActivity::new));
        add(toggle(org.telegram.luckgram.doublebottom.LuckgramDoubleBottom.FEATURE_KEY, ACCOUNT_PRIVACY, false,
            "双重空间", "Double space",
            "用第二个密码解锁时只显示选定的账号", "A second passcode that shows only the accounts you pick")
            .subpage(org.telegram.luckgram.doublebottom.LuckgramDoubleBottomActivity::new)
            .confirmEnable(org.telegram.luckgram.doublebottom.LuckgramDoubleBottomActivity::confirmEnable)
            .confirmDisable(org.telegram.luckgram.doublebottom.LuckgramDoubleBottomActivity::confirmDisable)
            .hiddenWhen(org.telegram.luckgram.doublebottom.LuckgramDoubleBottom::isActive));
        add(toggle(org.telegram.luckgram.procommunity.ProCommunityLogic.FEATURE_KEY, ACCOUNT_PRIVACY, true,
            "Pro 社群", "Pro community",
            "Luckgram Pro 页显示「加入 Pro 社群」，一键进 Pro 用户私密群", "Show \"Join the Pro community\" on the Luckgram Pro page to join the private Pro group")
            .subpage(org.telegram.luckgram.account.LuckgramProActivity::new));

        // ---- 消息与语言 / Messages & Language
        add(toggle(org.telegram.luckgram.compactinput.LuckgramCompactInput.FEATURE_KEY, MESSAGES_LANGUAGE, true,
            "精简输入栏", "Compact input bar",
            "输入栏只留表情、语音和「+」，附件和 Luckgram 功能都在「+」面板里", "Keep only emoji, voice and \"+\" in the input bar; attachments and Luckgram tools live in the \"+\" panel"));
        add(toggle(org.telegram.luckgram.voicebar.LuckgramVoiceBar.FEATURE_KEY, MESSAGES_LANGUAGE, true,
            "按住说话", "Hold to talk",
            "输入框左边切换成「按住 说话」：松开发送，左滑取消，右滑转文字（需开启精简输入栏）", "Switch the input field to \"Hold to talk\": release to send, slide left to cancel, right to convert to text (needs the compact input bar)"));
        add(toggle(org.telegram.luckgram.selectall.SelectAllFromSender.SETTING_KEY, MESSAGES_LANGUAGE, true,
            "全选某人的消息", "Select all from sender",
            "长按消息一次选中这个人在本聊天的全部消息", "Long-press a message to select everything its sender wrote here"));
        add(toggle(org.telegram.luckgram.ocr.LuckgramOcr.FEATURE_KEY, MESSAGES_LANGUAGE, true,
            "图片识别文字", "Text in images",
            "长按图片「识别文字」，本机识别后可复制、翻译、问 AI", "Long-press a photo to recognize its text on the device, then copy, translate or ask AI"));
        add(toggle(org.telegram.luckgram.savedirect.SaveToSaved.SETTING_KEY, MESSAGES_LANGUAGE, true,
            "一键收藏", "Save in one tap",
            "消息菜单里一点就存到收藏夹", "Save a message to Saved Messages straight from its menu"));
        add(toggle("translate_out", MESSAGES_LANGUAGE, true,
            "发送前翻译", "Translate before sending",
            "按聊天开启：写自己的语言，发出去的是对方的语言（输入框「中 → EN」）", "Per chat: write in your language, send in theirs (\"中 → EN\" in the input field)")
            .subpage(org.telegram.luckgram.translateout.TranslateOutSettingsActivity::new));
        add(toggle(org.telegram.luckgram.translatein.TranslateInLogic.FEATURE_KEY, MESSAGES_LANGUAGE, true,
            "收到消息翻译", "Translate received messages",
            "长按或点消息旁的图标，译文显示在原文下方", "Long-press or tap the icon next to a message; the translation appears below the original")
            .subpage(org.telegram.luckgram.translatein.TranslateInSettingsActivity::new));
        add(toggle(org.telegram.luckgram.imagetranslate.ImageTranslateLogic.FEATURE_KEY, MESSAGES_LANGUAGE, true,
            "图片翻译", "Translate images",
            "把图片里的文字翻译后覆盖显示在原图上；只发送识别出的文字，不上传图片", "Shows the translation over the text in an image; only the recognized text is sent, never the image")
            .subpage(org.telegram.luckgram.imagetranslate.ImageTranslateSettingsActivity::new));
        add(toggle("quick_replies", MESSAGES_LANGUAGE, true,
            "快捷回复", "Quick replies",
            "把常用回复存成模板，输入框里一点就填入", "Save frequent replies as templates and insert them with one tap")
            .subpage(org.telegram.luckgram.quickreplies.QuickRepliesManageActivity::new));

        // ---- 媒体、通话与存储 / Media, Calls & Storage
        add(toggle(org.telegram.luckgram.callrec.CallRecSettings.KEY_ENABLED, MEDIA_CALLS_STORAGE, false,
            "通话录音", "Call recording",
            "一对一通话中录音，挂断后保存到收藏夹", "Record one-on-one calls and save them to Saved Messages")
            .subpage(org.telegram.luckgram.callrec.CallRecSettingsActivity::new)
            // Legal reminder before it is switched on (spec 04 §1, #58).
            .confirmEnable(org.telegram.luckgram.callrec.CallRecSettingsActivity::confirmEnable));
        add(toggle(ROUND_VIDEO_FROM_GALLERY, MEDIA_CALLS_STORAGE, true,
            "相册视频发成圆形视频", "Gallery video as round video",
            "附件菜单里选一个视频，可作为圆形视频发送", "Send a video from the gallery as a round video message"));

        // ---- 资料与整理 / Profiles & Organization
        add(toggle(org.telegram.luckgram.hiddenchats.LuckgramHiddenChats.FEATURE_KEY, PROFILE_ORGANIZE, true,
            "隐藏聊天", "Hidden chats",
            "把聊天从列表里藏起来，下拉列表找回", "Hide chats from the list; pull down to find them")
            .subpage(org.telegram.luckgram.hiddenchats.LuckgramHiddenChatsActivity::new)
            .onToggled(org.telegram.luckgram.hiddenchats.LuckgramHiddenChats::onToggled));
        add(toggle(org.telegram.luckgram.scan.ScanLogic.FEATURE_KEY, PROFILE_ORGANIZE, true,
            "扫一扫和代理配置", "Scan and proxy settings",
            "聊天列表「⋮」菜单最上面：扫一扫加好友、代理配置", "At the top of the chat list's \"⋮\" menu: scan to add friends, proxy settings"));
        add(toggle(org.telegram.luckgram.xray.XrayManager.FEATURE_KEY, PROFILE_ORGANIZE, true,
            "内置代理内核", "Built-in proxy core",
            "在 App 内运行 Xray，可直接使用 VLESS、VMess、Trojan、Shadowsocks 节点；只代理 Luckgram 自己的流量，不用 VPN。开源组件：Xray-core（MPL-2.0，github.com/XTLS/Xray-core）、libXray（MIT，github.com/XTLS/libXray）",
            "Runs Xray inside the app so VLESS, VMess, Trojan and Shadowsocks nodes work; only Luckgram's own traffic, no VPN. Open source: Xray-core (MPL-2.0, github.com/XTLS/Xray-core), libXray (MIT, github.com/XTLS/libXray)")
            .onToggled(org.telegram.luckgram.xray.XrayManager::onToggled));
        add(toggle(org.telegram.luckgram.notes.UserNotesStore.FEATURE_KEY, PROFILE_ORGANIZE, true,
            "私人备注", "Private notes",
            "给联系人、群组和频道写只有自己能看到的备注", "Notes about contacts, groups and channels that only you can see")
            .subpage(org.telegram.luckgram.notes.UserNotesListActivity::new));
        add(toggle(org.telegram.luckgram.keywordfolders.KeywordFolderController.SETTING_KEY, PROFILE_ORGANIZE, true,
            "关键词文件夹", "Keyword folders",
            "按关键词自动归类聊天（只在本机）", "Group chats by keyword (this device only)"));
        add(toggle(org.telegram.luckgram.profileinfo.ProfileInfoFeature.FEATURE_KEY, PROFILE_ORGANIZE, true,
            "资料详情", "Profile details",
            "资料页显示 ID、大致注册时间，简介里的链接可以点开", "Show ID and approximate registration date; links in bios are clickable"));
        add(toggle(org.telegram.luckgram.sharedactivity.SharedActivityLoader.SETTING_KEY, PROFILE_ORGANIZE, true,
            "共同群动态", "Activity in shared groups",
            "用户资料页显示对方最近在共同群组里发的消息", "Show a user's recent messages in your groups in common on their profile"));

        // ---- 发现 / Discover
        add(toggle(org.telegram.luckgram.nearby.NearbyLogic.FEATURE_KEY, DISCOVER, true,
            "附近的人", "People Nearby",
            "「发现」里的入口：找到附近同样开启的 Luckgram 用户", "Entry in Discover: find Luckgram users nearby who turned it on"));
        add(toggle(org.telegram.luckgram.square.SquareLogic.FEATURE_KEY, DISCOVER, true,
            "广场", "Square",
            "「发现」里的入口：所有 Luckgram 用户的公开动态，发图文短帖、点赞、评论", "Entry in Discover: a public feed for all Luckgram users with short posts, likes and comments")
            .subpage(org.telegram.luckgram.square.SquareActivity::new));

        // ---- AI
        add(toggle(AI_ASSISTANT, AI, true,
            "AI 助手", "AI assistant",
            "聊天列表顶部的「AI」按钮：提问、总结、改写、讲解、解题", "The \"AI\" button on the chat list: ask, summarize, rewrite, explain, solve"));
        add(toggle(AI_IMAGE, AI, true,
            "AI 画图", "AI images",
            "在 AI 助手里描述画面生成图片，可发送、保存、重画", "Describe a picture in the AI assistant; send, save or redraw it"));
        add(toggle(AI_AGENTS, AI, true,
            "AI 智能体", "AI agents",
            "AI 助手里的旅行规划师、文案写手等，也能自己创建", "Travel planner, copywriter and more in the AI assistant, or make your own"));
        add(toggle(AI_AGENT_MARKET, AI, true,
            "智能体市场", "Agent market",
            "「智能体」里的「市场」：按分类浏览、搜索更多智能体，部分 Pro 专享", "\"Market\" in Agents: browse and search more agents by category, some for Pro"));
        add(toggle(AI_ASSISTANT_ROW, AI, true,
            "聊天列表置顶「Luckgram AI」", "Pin \"Luckgram AI\" in the chat list",
            "在聊天列表顶部显示一行 AI 助手入口", "Show an AI assistant row at the top of the chat list"));
        add(toggle(AI_WRITING, AI, true,
            "AI 写作", "AI writing",
            "输入框里的 ✦ 按钮：润色、更正式、更友好、更简短、修正语法", "The ✦ button in the message field: polish, formal, friendly, shorter, grammar"));
        add(toggle(AI_POST, AI, true,
            "AI 写帖子", "AI posts",
            "有发帖权限的频道里，✦ 菜单的「写帖子」：按频道风格生成帖子", "\"Write a post\" in the ✦ menu of channels you can post in, in the channel's style"));
        add(toggle(AI_REPLY, AI, true,
            "AI 回复", "AI reply",
            "✦ 菜单里的「帮我回复」：根据对话和草稿给出 3 条候选", "\"Help me reply\" in the ✦ menu: 3 suggestions from the chat and your draft"));
        add(toggle(AI_ADVISOR, AI, true,
            "狗头军师", "Relationship advisor",
            "✦ 菜单里的「狗头军师」：按开源技能「狗头军师」的流程和知识库分析这段聊天，给出建议和可直接发送或填入的回复", "\"Relationship advisor\" in the ✦ menu: analyses the chat by the open-source goutoujunshi skill and its references, with advice and replies to send or use"));
        add(toggle(AI_ADVISOR_MEMORY, AI, false,
            "狗头军师的画像", "Advisor profiles",
            "为每个聊天对象保存画像：你自己写的，加上军师每次分析后自动补充和修正的；只存在这台手机，面板里可查看、撤销、清空，关闭开关会全部删除", "Keeps a profile of each person: what you wrote plus what the advisor adds after every analysis; stored on this phone only, you can see, undo and clear it in the panel, turning this off deletes them all")
            .onToggled(org.telegram.luckgram.advisor.AiAdvisorFeature::onMemoryToggled));
        add(toggle(FREE_TRANSCRIBE, AI, true,
            "免费语音转文字", "Free voice-to-text",
            "不需要会员，把语音消息和圆形视频转成文字", "Transcribe voice and video messages without Premium"));
        add(toggle(DICTATION, AI, true,
            "语音输入", "Voice input",
            "输入框旁的按钮，说话即可输入文字", "A button in the message field to type by speaking"));
        add(toggle(DICTATION_AI_TIDY, AI, false,
            "语音输入 AI 整理", "Tidy voice input with AI",
            "去掉口头禅、补全标点，语言不变", "Remove filler words and add punctuation, same language"));
        add(toggle(AI_SUMMARY, AI, true,
            "聊天总结", "Chat summary",
            "未读多时一键总结要点，点引用跳回原消息，还能就这些消息提问", "Summarize many unread messages, jump to the source, ask about them"));

        add(toggle(org.telegram.luckgram.cicy.LuckgramCicy.FEATURE_KEY, AI, false,
            "CiCy 智能体", "CiCy agents",
            "「+」面板里的「CiCy」：登录 CiCy 后查看自己的电脑，和上面的智能体对话（需开启精简输入栏）", "\"CiCy\" in the \"+\" panel: sign in to CiCy, see your computers and chat with their agents (needs the compact input bar)"));

        // ---- 调试 / Debug (debug builds or unlocked debug tools only)
        add(toggle(DEBUG_DEMO, DEBUG, false,
            "测试开关", "Test switch",
            "仅用于验证开关框架，不影响任何功能", "Only for testing the switch framework; changes nothing")
            .debugOnly());
    }

    public static List<LuckgramFeature> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static LuckgramFeature find(String key) {
        for (LuckgramFeature f : ALL) {
            if (f.key.equals(key)) {
                return f;
            }
        }
        return null;
    }
}
