package org.telegram.luckgram.advisor;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.luckgram.LuckgramAI;
import org.telegram.luckgram.LuckgramAIError;
import org.telegram.luckgram.LuckgramFeatures;
import org.telegram.luckgram.LuckgramSettings;
import org.telegram.luckgram.LuckgramStrings;
import org.telegram.luckgram.writing.AiWritingRegistry;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "狗头军师" in the ✦ menu of the message field. It works by the open-source goutoujunshi skill
 * (MIT, shipped whole in assets/goutoujunshi) and writes no rules of its own: a first request picks
 * the references the skill says to load, a second one answers with the skill's five steps. The
 * panel shows them in the skill's order, with replies to send (only on my own tap), fill into the
 * field (undoable) or copy, and keeps a portrait of the person that grows with every analysis.
 * Portraits are stored on this device only when the memory switch is on; otherwise they live for
 * the open panel. Same requests and parsing as desktop (ai_advisor).
 */
public final class AiAdvisorFeature {

    private AiAdvisorFeature() {
    }

    private static final String PREFS_PREFIX = "luckgram_advisor_";
    /** Every portrait of the account, {@link AiAdvisorText#serializeBook}. */
    private static final String KEY_BOOK = "book";
    /** One line per chat, before the portraits. */
    private static final String OLD_KEY_MEMO = "m_";
    private static final String OLD_KEY_TIME = "t_";

    private static final String SKILL_ASSETS = "goutoujunshi";
    /** The skill's repository on GitHub, named above its licence (no link: the app opens nothing). */
    private static final String SKILL_SOURCE = "goutoujunshi · shengjidaguai-china/goutoujunshi";

    private static final int MAX_BODY_HEIGHT = 320;

    public static boolean isEnabled() {
        return LuckgramSettings.isEnabled(LuckgramFeatures.AI_ADVISOR);
    }

    public static boolean isMemoryEnabled() {
        return LuckgramSettings.isEnabled(LuckgramFeatures.AI_ADVISOR_MEMORY);
    }

    /** The registration line used by AiWritingFeatures. */
    public static AiWritingRegistry.MenuItem menuItem() {
        return new AiWritingRegistry.MenuItem("ai_advisor", "狗头军师", "Relationship advisor", R.drawable.msg_contacts, AiAdvisorText.MENU_ORDER)
            .allowEmptyText()
            .visibleWhen(host -> isEnabled() && fits(host.getChatActivity()))
            .onClick(host -> new Panel(host).show());
    }

    /** Not in Saved Messages, bots, service chats, broadcast channels and secret chats. */
    static boolean fits(ChatActivity chat) {
        if (chat == null || chat.getCurrentEncryptedChat() != null) return false;
        TLRPC.User user = chat.getCurrentUser();
        if (user != null) {
            return !UserObject.isUserSelf(user) && !user.bot && !UserObject.isService(user.id);
        }
        TLRPC.Chat c = chat.getCurrentChat();
        return c != null && !ChatObject.isChannelAndNotMegaGroup(c);
    }

    /**
     * The host sends to the chat itself, as a plain message now. In a topic, a comments thread, a
     * direct-messages channel or the scheduled / quick-reply lists that would be the wrong place,
     * so there it is fill and copy only.
     */
    static boolean canSend(ChatActivity chat) {
        return chat != null
            && chat.getChatMode() == ChatActivity.MODE_DEFAULT
            && chat.getThreadId() == 0
            && !chat.isTopic
            && !ChatObject.isMonoForum(chat.getCurrentChat());
    }

    private static String messageText(MessageObject m) {
        String text = m.messageOwner.message;
        if (!TextUtils.isEmpty(text)) return text;
        if (m.isPhoto()) return LuckgramStrings.get("[图片]", "[Photo]");
        if (m.isVoice()) {
            // What was said, when the voice message is already transcribed.
            String heard = m.messageOwner.voiceTranscriptionFinal && m.messageOwner.voiceTranscription != null
                ? m.messageOwner.voiceTranscription.trim() : "";
            return heard.isEmpty()
                ? LuckgramStrings.get("[语音]", "[Voice message]")
                : LuckgramStrings.get("[语音] ", "[Voice message] ") + heard;
        }
        if (m.isVideo() || m.isRoundVideo()) return LuckgramStrings.get("[视频]", "[Video]");
        if (m.isSticker() || m.isAnimatedSticker()) return LuckgramStrings.get("[贴纸]", "[Sticker]");
        if (m.getDocument() != null) return LuckgramStrings.get("[文件]", "[File]");
        return "";
    }

    /** Recent messages, oldest first. */
    static List<AiAdvisorText.Line> lines(ChatActivity chat) {
        ArrayList<AiAdvisorText.Line> lines = new ArrayList<>();
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        ArrayList<MessageObject> messages = chat.messages;
        for (int i = 0; i < messages.size() && lines.size() < AiAdvisorText.CONTEXT_MESSAGES; i++) {
            MessageObject m = messages.get(i);
            if (m == null || m.messageOwner == null || m.getId() == 0 || m.isDateObject || m.messageOwner instanceof TLRPC.TL_messageService) {
                continue;
            }
            String text = messageText(m);
            if (TextUtils.isEmpty(text)) continue;
            long senderId = m.getSenderId();
            String name = "";
            if (!m.isOutOwner()) {
                TLRPC.User u = chat.getMessagesController().getUser(senderId);
                if (u != null) {
                    name = UserObject.getUserName(u);
                } else {
                    TLRPC.Chat c = chat.getMessagesController().getChat(-senderId);
                    name = c != null ? c.title : "";
                }
            }
            String time = format.format(new Date(m.messageOwner.date * 1000L));
            lines.add(0, new AiAdvisorText.Line(senderId, m.isOutOwner(), name, time, text));
        }
        return lines;
    }

    // ------------------------------------------------------------------ the skill (assets)

    private static AiAdvisorText.Skill skill;

    /** The bundled skill, read once from assets/goutoujunshi. */
    static AiAdvisorText.Skill skill() {
        if (skill == null) {
            final AssetManager assets = ApplicationLoader.applicationContext.getAssets();
            skill = AiAdvisorText.Skill.load(new AiAdvisorText.Skill.Source() {
                @Override
                public String read(String path) {
                    try (InputStream in = assets.open(SKILL_ASSETS + "/" + path)) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buffer = new byte[16384];
                        int n;
                        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                        return new String(out.toByteArray(), StandardCharsets.UTF_8);
                    } catch (Exception e) {
                        return null;
                    }
                }

                @Override
                public List<String> list(String folder) {
                    try {
                        String[] names = assets.list(SKILL_ASSETS + "/" + folder);
                        return names == null ? new ArrayList<>() : Arrays.asList(names);
                    } catch (Exception e) {
                        return new ArrayList<>();
                    }
                }
            });
        }
        return skill;
    }

    // ------------------------------------------------------------------ portraits (this device only)

    private static SharedPreferences prefsFor(long selfId) {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_PREFIX + selfId, Context.MODE_PRIVATE);
    }

    private static SharedPreferences prefs(int account) {
        long selfId = UserConfig.getInstance(account).getClientUserId();
        return selfId == 0 ? null : prefsFor(selfId);
    }

    /** Nothing is read or kept unless I agreed to it. */
    static AiAdvisorText.Book loadBook(int account) {
        SharedPreferences p = isMemoryEnabled() ? prefs(account) : null;
        return p == null ? new AiAdvisorText.Book() : AiAdvisorText.parseBook(p.getString(KEY_BOOK, ""));
    }

    private static void saveBook(int account, AiAdvisorText.Book book) {
        SharedPreferences p = prefs(account);
        if (p == null) return;
        SharedPreferences.Editor e = p.edit();
        for (String key : p.getAll().keySet()) {
            // the one-line memos of the previous version go
            if (key.startsWith(OLD_KEY_MEMO) || key.startsWith(OLD_KEY_TIME)) e.remove(key);
        }
        e.putString(KEY_BOOK, AiAdvisorText.serializeBook(book)).apply();
    }

    /** Removes everything kept for the account. Called on logout and account deletion. */
    public static void wipeAccount(int account, long selfId) {
        if (selfId == 0) return;
        prefsFor(selfId).edit().clear().commit();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                ApplicationLoader.applicationContext.deleteSharedPreferences(PREFS_PREFIX + selfId);
            }
        } catch (Exception ignore) {
        }
    }

    /** The memory switch: turning it off deletes the portraits (and old memos) of every account. */
    public static void onMemoryToggled(Boolean enabled) {
        if (enabled != null && enabled) return;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) continue;
            wipeAccount(a, UserConfig.getInstance(a).getClientUserId());
        }
    }

    // ------------------------------------------------------------------ panel

    /** Grows with its content up to a limit; shrinks further when the panel has less room. */
    private static final class BoundedScroll extends ScrollView {
        BoundedScroll(Context ctx) {
            super(ctx);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(heightSpec);
            if (mode != MeasureSpec.EXACTLY) {
                int cap = dp(MAX_BODY_HEIGHT);
                if (mode == MeasureSpec.AT_MOST) cap = Math.min(cap, MeasureSpec.getSize(heightSpec));
                heightSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private static final int PAGE_ADVICE = 0;
    private static final int PAGE_PORTRAIT = 1;
    private static final int PAGE_LICENSE = 2;

    private static final class Link {
        final String text;
        final Runnable run;

        Link(String text, Runnable run) {
            this.text = text;
            this.run = run;
        }
    }

    private static final class Panel {
        final AiWritingRegistry.Host host;
        final int account;
        /** The chat the panel was opened in: the portrait always belongs to it. */
        final long dialogId;
        final Context ctx;
        final LinearLayout root;
        final ScrollView scroll;
        final LinearLayout body;
        final TextView undo;
        final TextView again;
        final TextView profile;
        EditTextBoldCursor aboutMe;
        EditTextBoldCursor aboutThem;

        LuckgramAI.Request request;
        /** Answers of a cancelled or replaced request are ignored. */
        int run;
        /** The user's own text when the panel opened, sent as their note. */
        String note = "";
        List<AiAdvisorText.Line> lines = new ArrayList<>();
        List<String> references = new ArrayList<>();
        AiAdvisorText.Advice advice = new AiAdvisorText.Advice();
        String status = "";
        /** What I wrote about myself. */
        String me = "";
        /** This person's; kept only if I agreed. */
        AiAdvisorText.Portrait portrait;
        final Set<Integer> more = new HashSet<>();
        int page = PAGE_ADVICE;
        /** This analysis changed the portrait. */
        boolean updated;
        boolean picked;
        /** Said no to keeping it: not asked again here. */
        boolean declined;
        boolean closed;

        Panel(AiWritingRegistry.Host host) {
            this.host = host;
            this.account = host.getCurrentAccount();
            this.dialogId = host.getDialogId();
            this.ctx = host.getContext();
            AiAdvisorText.Book book = loadBook(account);
            me = book.me;
            portrait = AiAdvisorText.findPortrait(book, dialogId);

            root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(4), dp(4), dp(4), dp(4));

            LinearLayout header = new LinearLayout(ctx);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = label(14, Theme.key_windowBackgroundWhiteGrayText2);
            String name = chatName();
            title.setText(LuckgramStrings.get("狗头军师", "Advisor") + (name.isEmpty() ? "" : " · " + name));
            title.setTypeface(AndroidUtilities.bold());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(dp(10), 0, 0, 0);
            header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            undo = button(LuckgramStrings.get("撤销填入", "Undo"));
            undo.setVisibility(View.GONE);
            undo.setOnClickListener(v -> {
                host.undo();
                picked = false;
                undo.setVisibility(View.GONE);
            });
            header.addView(undo);
            TextView close = button("✕");
            close.setContentDescription(LuckgramStrings.get("关闭", "Close"));
            close.setOnClickListener(v -> close());
            header.addView(close);
            root.addView(header);

            body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(0, 0, 0, dp(6));
            scroll = new BoundedScroll(ctx);
            scroll.addView(body);
            // weight: when the keyboard leaves less room, the body shrinks and the footer stays
            root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout footer = new LinearLayout(ctx);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            again = button(LuckgramStrings.get("重新分析", "Analyse again"));
            again.setOnClickListener(v -> {
                // What I wrote in the field since is my note for this round,
                // unless it is a reply I filled in from here.
                if (!picked) note = fieldText();
                generate();
            });
            footer.addView(again);
            profile = button(LuckgramStrings.get("画像", "Profile"));
            profile.setOnClickListener(v -> {
                page = PAGE_PORTRAIT;
                render();
            });
            footer.addView(profile);
            root.addView(footer);

            // The chat keeps its latest messages above the panel instead of under it.
            root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (b - t != ob - ot) AndroidUtilities.runOnUIThread(this::reserve);
            });
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    AndroidUtilities.runOnUIThread(Panel.this::reserve);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    AndroidUtilities.runOnUIThread(() -> {
                        reserve();
                        // taken out of the container (another panel replaced it), not just covered by a screen
                        if (root.getParent() == null) cancel();
                    });
                }
            });
        }

        // -------------------------------------------------------------- small things

        private String chatName() {
            ChatActivity chat = host.getChatActivity();
            if (chat == null) return "";
            TLRPC.User user = chat.getCurrentUser();
            if (user != null) {
                String first = UserObject.getFirstName(user);
                return first == null ? "" : first;
            }
            TLRPC.Chat c = chat.getCurrentChat();
            return c != null && c.title != null ? c.title : "";
        }

        private String fieldText() {
            CharSequence text = host.getText();
            return text == null ? "" : text.toString();
        }

        private void reserve() {
            ChatActivity chat = host.getChatActivity();
            if (chat == null) return;
            boolean shown = !closed && root.getParent() != null && root.isAttachedToWindow();
            chat.setLuckgramInputPanelReserve(shown ? root.getHeight() + dp(6) : 0);
        }

        private void cancel() {
            run++;
            if (request != null) {
                request.cancel();
                request = null;
            }
        }

        private void close() {
            closed = true;
            cancel();
            if (aboutMe != null) AndroidUtilities.hideKeyboard(aboutMe);
            host.hidePanel(root);
            reserve();
        }

        private void toast(String text) {
            ChatActivity chat = host.getChatActivity();
            if (chat != null) BulletinFactory.of(chat).createSimpleBulletin(R.raw.copy, text).show();
        }

        // -------------------------------------------------------------- views

        private TextView label(int size, int colorKey) {
            TextView t = new TextView(ctx);
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
            t.setTextColor(Theme.getColor(colorKey));
            return t;
        }

        private TextView button(String text) {
            TextView t = label(14, Theme.key_windowBackgroundWhiteBlueText);
            t.setText(text);
            t.setTypeface(AndroidUtilities.bold());
            t.setSingleLine(true);
            t.setPadding(dp(10), dp(6), dp(10), dp(6));
            t.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            return t;
        }

        private TextView addLabel(LinearLayout to, String text, int size, int colorKey, int top) {
            TextView t = label(size, colorKey);
            t.setText(text);
            t.setLineSpacing(dp(2), 1f);
            t.setPadding(dp(10), dp(top), dp(10), 0);
            to.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return t;
        }

        private TextView addSub(String text) {
            return addLabel(body, text, 13, Theme.key_windowBackgroundWhiteGrayText, 8);
        }

        private void addSection(String title, String text) {
            if (TextUtils.isEmpty(text)) return;
            addSub(title);
            addLabel(body, text, 15, Theme.key_windowBackgroundWhiteBlackText, 3);
        }

        /** A row of text buttons; it scrolls sideways when they do not fit. */
        private void addLinks(LinearLayout to, List<Link> links) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (Link link : links) {
                TextView b = button(link.text);
                b.setOnClickListener(v -> {
                    if (!closed) link.run.run();
                });
                row.addView(b);
            }
            HorizontalScrollView wrap = new HorizontalScrollView(ctx);
            wrap.setHorizontalScrollBarEnabled(false);
            wrap.addView(row);
            to.addView(wrap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        }

        private static String bullets(List<String> rows) {
            StringBuilder b = new StringBuilder();
            for (String row : rows) {
                if (b.length() > 0) b.append('\n');
                b.append("• ").append(row);
            }
            return b.toString();
        }

        private static String labeled(String label, String text) {
            return TextUtils.isEmpty(text) ? "" : label + text;
        }

        private static String rows(String... rows) {
            StringBuilder b = new StringBuilder();
            for (String row : rows) {
                if (TextUtils.isEmpty(row)) continue;
                if (b.length() > 0) b.append('\n');
                b.append(row);
            }
            return b.toString();
        }

        private static String referenceNames(List<String> paths) {
            StringBuilder b = new StringBuilder();
            for (String path : paths) {
                String name = path.substring(path.lastIndexOf('/') + 1);
                if (name.endsWith(".md")) name = name.substring(0, name.length() - 3);
                if (b.length() > 0) b.append(LuckgramStrings.get("、", ", "));
                b.append(name);
            }
            return b.toString();
        }

        // -------------------------------------------------------------- storage

        /** Keeps the profile and this portrait, only when I agreed to it. */
        private void persist() {
            if (!isMemoryEnabled() || dialogId == 0) return;
            AiAdvisorText.Book book = loadBook(account);
            book.me = AiAdvisorText.cleanProfile(me);
            portrait.peerId = dialogId;
            portrait.date = System.currentTimeMillis() / 1000;
            AiAdvisorText.putPortrait(book, portrait);
            saveBook(account, book);
        }

        /** The switch in Luckgram settings; false when it can not be turned on here. */
        private boolean allowKeeping() {
            LuckgramSettings.setEnabled(LuckgramFeatures.AI_ADVISOR_MEMORY, true);
            if (!isMemoryEnabled()) {
                declined = true;
                toast(LuckgramStrings.get("当前无法开启保存", "Keeping profiles is not available now"));
                return false;
            }
            persist();
            return true;
        }

        // -------------------------------------------------------------- pages

        private void addReply(int index) {
            final AiAdvisorText.Reply reply = advice.replies.get(index);
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(0, 0, 0, dp(4));
            card.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.getColor(Theme.key_windowBackgroundGray)));
            body.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8, 8, 8, 0));

            String pick = index == 0 && advice.replies.size() > 1 ? LuckgramStrings.get("首选", "First choice") : "";
            String caption = pick.isEmpty() || reply.tag.isEmpty() ? pick + reply.tag : pick + " · " + reply.tag;
            if (!caption.isEmpty()) {
                addLabel(card, caption, 13, Theme.key_windowBackgroundWhiteGrayText, 8);
            }
            addLabel(card, reply.text, 15, Theme.key_windowBackgroundWhiteBlackText, caption.isEmpty() ? 8 : 3);

            final String details = rows(
                labeled(LuckgramStrings.get("时机：", "When: "), reply.when),
                labeled(LuckgramStrings.get("代价：", "Cost: "), reply.cost),
                labeled(LuckgramStrings.get("后续：", "Then: "), reply.next));
            final boolean shown = more.contains(index);
            final String text = reply.text;
            ArrayList<Link> links = new ArrayList<>();
            if (canSend(host.getChatActivity())) {
                links.add(new Link(LuckgramStrings.get("发送", "Send"), () -> {
                    if (!canSend(host.getChatActivity())) return;
                    // My own tap on this one reply sends it, like the Send button.
                    // Sending clears the field: my own text comes back.
                    String mine = note;
                    host.send(text, false);
                    if (!mine.trim().isEmpty()) host.setText(mine, false);
                    close();
                }));
            }
            links.add(new Link(LuckgramStrings.get("填入输入框", "Use this"), () -> {
                // Fills the field (undo restores my text), never sends.
                host.setText(text, !picked);
                picked = true;
                undo.setVisibility(View.VISIBLE);
            }));
            links.add(new Link(LuckgramStrings.get("复制", "Copy"), () -> {
                if (AndroidUtilities.addToClipboard(text)) toast(LuckgramStrings.get("已复制", "Copied"));
            }));
            if (!details.isEmpty()) {
                links.add(new Link(shown ? LuckgramStrings.get("收起", "Less") : LuckgramStrings.get("时机与后续", "When and then"), () -> {
                    if (!more.remove(index)) more.add(index);
                    render();
                }));
            }
            addLinks(card, links);
            if (shown && !details.isEmpty()) {
                addLabel(card, details, 13, Theme.key_windowBackgroundWhiteGrayText, 2).setPadding(dp(10), dp(2), dp(10), dp(6));
            }
        }

        /** The skill's one sentence of consent, before anything is kept. */
        private void addConsent() {
            addSub(LuckgramStrings.get(
                "是否允许狗头军师在本机保存精简关系档案？同意后会自动更新，每次提示变更，可随时查看、撤销或删除。",
                "Let the advisor keep a short relationship profile on this device? It updates itself, tells you each change, and you can see, undo or delete it at any time."));
            addLinks(body, Arrays.asList(
                new Link(LuckgramStrings.get("允许", "Allow"), () -> {
                    allowKeeping();
                    render();
                }),
                new Link(LuckgramStrings.get("不用", "No"), () -> {
                    declined = true;
                    render();
                })));
        }

        private void renderAdvice() {
            final boolean busy = request != null;
            final boolean ready = !busy && !advice.isEmpty();

            if (!status.isEmpty()) addSub(status);
            if (ready && me.isEmpty() && portrait.mine.isEmpty()) {
                addSub(LuckgramStrings.get(
                    "还没有建档，军师先按聊天判断。点下面「画像」补充你和对方的情况会更准。",
                    "No profile yet: this goes by the chat alone. \"Profile\" below makes it better."));
            }
            if (!advice.alert.isEmpty()) {
                addLabel(body, advice.alert, 15, Theme.key_text_RedBold, 8);
            }
            // The skill's five steps, in its order.
            addSection(LuckgramStrings.get("一、情绪落地", "1. Feelings first"), advice.feeling);
            addSection(LuckgramStrings.get("二、事实拆分 · 已知事实", "2. Facts"), bullets(advice.facts));
            addSection(LuckgramStrings.get("合理推测", "Guesses"), bullets(advice.guesses));
            addSection(LuckgramStrings.get("关键未知", "Still unknown"), bullets(advice.unknowns));
            addSection(LuckgramStrings.get("三、利益判断", "3. What serves you"), advice.judgment);
            addSection(LuckgramStrings.get("四、明确建议", "4. The advice"), rows(advice.pick, bullets(advice.reasons)));
            for (int i = 0; i < advice.replies.size(); i++) {
                addReply(i);
            }
            if (ready && advice.replies.isEmpty() && !advice.pick.isEmpty()) {
                addSub(LuckgramStrings.get("这一轮没有建议发的话。", "Nothing to send this round."));
            }
            addSection(LuckgramStrings.get("五、行动收束", "5. What now"), rows(
                labeled(LuckgramStrings.get("现在做：", "Now: "), advice.action),
                labeled(LuckgramStrings.get("观察与停止：", "Watch and stop: "), advice.window),
                labeled(LuckgramStrings.get("回来告诉我：", "Come back with: "), advice.signal)));
            if (!advice.questions.isEmpty()) {
                addSection(LuckgramStrings.get("军师想问你", "The advisor asks"), bullets(advice.questions));
                addLabel(body, LuckgramStrings.get(
                    "在「画像」里补充，或把回答写在输入框里再点「重新分析」。",
                    "Answer in \"Profile\", or write it in the field and analyse again."), 13, Theme.key_windowBackgroundWhiteGrayText, 3);
            }
            if (!ready) return;
            if (updated && portrait.canUndo) {
                addSub(LuckgramStrings.get("画像更新：", "Profile updated: ")
                    + (portrait.change.isEmpty() ? LuckgramStrings.get("已按这次分析补充", "from this analysis") : portrait.change)
                    + (isMemoryEnabled() ? "" : LuckgramStrings.get("（未保存）", " (not kept)")));
                addLinks(body, Arrays.asList(
                    new Link(LuckgramStrings.get("撤销这次更新", "Undo this update"), () -> {
                        updated = false;
                        AiAdvisorText.undoLearn(portrait);
                        persist();
                        render();
                    }),
                    new Link(LuckgramStrings.get("看画像", "See the profile"), () -> {
                        page = PAGE_PORTRAIT;
                        render();
                    })));
            }
            if (!isMemoryEnabled() && !declined && !portrait.isEmpty()) {
                addConsent();
            }
            if (!references.isEmpty()) {
                addSub(LuckgramStrings.get("本次参考：", "References: ") + referenceNames(references));
            }
        }

        private EditTextBoldCursor addField(String text) {
            EditTextBoldCursor f = new EditTextBoldCursor(ctx);
            f.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            f.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            f.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
            f.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            f.setHint(LuckgramStrings.get("不知道可留空，也可以直接讲故事", "Leave blank what you don't know, or just tell the story"));
            f.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.getColor(Theme.key_windowBackgroundGray)));
            f.setPadding(dp(10), dp(8), dp(10), dp(8));
            f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            f.setMinLines(2);
            f.setMaxLines(5);
            f.setVerticalScrollBarEnabled(true);
            f.setGravity(Gravity.TOP | Gravity.LEFT);
            f.setText(text);
            body.addView(f, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8, 4, 8, 0));
            return f;
        }

        /** Takes what is typed on the portrait page and keeps it (when allowed). */
        private void saveFields() {
            if (aboutMe != null) me = AiAdvisorText.cleanProfile(aboutMe.getText().toString());
            if (aboutThem != null) portrait.mine = AiAdvisorText.cleanProfile(aboutThem.getText().toString());
            persist();
        }

        private void renderPortrait() {
            addSub(LuckgramStrings.get(
                "你：MBTI / 主观综合评分 0–100 / 主要优势和短板",
                "You: MBTI / your own overall score 0–100 / strengths and weak points"));
            aboutMe = addField(me);
            addSub(LuckgramStrings.get(
                "对方和这段关系：称呼 / MBTI / 主观综合评分 0–100 / 当前关系；怎么认识、发展多久、最近三件关键事件；你的目标（推进、确认、修复、比较选择还是退出）",
                "Them and the two of you: name / MBTI / your own overall score 0–100 / where you stand; how you met, how long, the last three key events; your goal"));
            aboutThem = addField(portrait.mine);

            final String learned = AiAdvisorText.learnedText(portrait.learned);
            addSection(
                LuckgramStrings.get("军师学到的（每次分析后自动补充和修正）", "What the advisor learned (updated after every analysis)"),
                learned.isEmpty() ? LuckgramStrings.get("还没有，分析一次就会开始记。", "Nothing yet.") : learned);

            ArrayList<Link> links = new ArrayList<>();
            links.add(new Link(LuckgramStrings.get("保存并重新分析", "Save and analyse"), () -> {
                saveFields();
                AndroidUtilities.hideKeyboard(aboutMe);
                generate();
            }));
            links.add(new Link(LuckgramStrings.get("返回", "Back"), () -> {
                AndroidUtilities.hideKeyboard(aboutMe);
                page = PAGE_ADVICE;
                render();
            }));
            if (!learned.isEmpty()) {
                links.add(new Link(LuckgramStrings.get("清空学到的", "Clear what was learned"), () -> {
                    saveFields();
                    portrait.learned = new AiAdvisorText.Learned();
                    portrait.before = new AiAdvisorText.Learned();
                    portrait.canUndo = false;
                    portrait.change = "";
                    updated = false;
                    persist();
                    render();
                }));
            }
            links.add(new Link(LuckgramStrings.get("开源许可", "Licence"), () -> {
                // what is typed stays for when the page comes back
                if (aboutMe != null) me = AiAdvisorText.cleanProfile(aboutMe.getText().toString());
                if (aboutThem != null) portrait.mine = AiAdvisorText.cleanProfile(aboutThem.getText().toString());
                AndroidUtilities.hideKeyboard(aboutMe);
                page = PAGE_LICENSE;
                render();
            }));
            addLinks(body, links);
            if (!isMemoryEnabled()) {
                addSub(LuckgramStrings.get(
                    "还没有允许保存：这些内容只在这一次面板里有效，关掉就没有了。",
                    "Not allowed to keep yet: this lasts only while the panel is open."));
                addLinks(body, Collections.singletonList(
                    new Link(LuckgramStrings.get("允许在本机保存", "Allow keeping it here"), () -> {
                        saveFields();
                        allowKeeping();
                        render();
                    })));
            }
        }

        /** The skill's copyright and permission notice, as MIT asks. */
        private void renderLicense() {
            addSub(SKILL_SOURCE);
            addSub(skill().license().trim());
            addLinks(body, Collections.singletonList(new Link(LuckgramStrings.get("返回", "Back"), () -> {
                page = PAGE_PORTRAIT;
                render();
            })));
        }

        void render() {
            body.removeAllViews();
            aboutMe = null;
            aboutThem = null;
            if (page == PAGE_LICENSE) {
                renderLicense();
            } else if (page == PAGE_PORTRAIT) {
                renderPortrait();
            } else {
                renderAdvice();
            }
            final boolean busy = request != null;
            again.setVisibility(page == PAGE_ADVICE ? View.VISIBLE : View.GONE);
            again.setEnabled(!busy);
            again.setAlpha(busy ? 0.5f : 1f);
            profile.setVisibility(page == PAGE_ADVICE && !busy ? View.VISIBLE : View.GONE);
        }

        // -------------------------------------------------------------- requests

        void show() {
            note = fieldText();
            host.showPanel(root);
            generate();
        }

        private void fail(String text) {
            request = null;
            status = text == null ? "" : text;
            render();
        }

        private AiAdvisorText.Background background() {
            AiAdvisorText.Background b = new AiAdvisorText.Background();
            b.me = me;
            b.them = portrait.mine;
            b.learned = portrait.learned;
            b.saved = isMemoryEnabled();
            return b;
        }

        private static int inputLimit() {
            return (int) Math.min(Integer.MAX_VALUE, LuckgramSettings.remoteLong("ai.max_input_chars", 60000));
        }

        private static String myName() {
            return LuckgramStrings.get("我", "Me");
        }

        private LuckgramAI.Request send(String content, LuckgramAI.ChatListener listener) {
            ChatActivity chat = host.getChatActivity();
            return LuckgramAI.getInstance().chat(chat == null ? ctx : chat.getParentActivity(), LuckgramAI.TASK_CHAT,
                Collections.singletonList(LuckgramAI.Message.user(content)), true, listener);
        }

        private void failed(LuckgramAIError error) {
            if (LuckgramAIError.CONSENT_DENIED.equals(error.code)) {
                close();
                return;
            }
            fail(error.getLocalizedMessage());
        }

        /** Step one, the skill's 按需加载: which references this problem needs. */
        void generate() {
            cancel();
            ChatActivity chat = host.getChatActivity();
            if (chat == null) {
                close();
                return;
            }
            advice = new AiAdvisorText.Advice();
            references = new ArrayList<>();
            updated = false;
            more.clear();
            page = PAGE_ADVICE;
            final AiAdvisorText.Skill skill = skill();
            if (skill.paths().isEmpty() || skill.instructions().trim().isEmpty()) {
                // never answer by rules of our own when the skill is not there
                fail(LuckgramStrings.get("狗头军师的技能文件缺失，请更新应用", "The advisor's skill files are missing. Please update the app"));
                return;
            }
            lines = lines(chat);
            status = LuckgramStrings.get("正在看这段聊天，挑需要的参考…", "Reading the chat, choosing references…");
            final int mine = run;
            request = send(AiAdvisorText.routeRequest(skill, lines, note, myName(), inputLimit(), background()), new LuckgramAI.ChatListener() {
                @Override
                public void onDelta(String delta, String text) {
                }

                @Override
                public void onComplete(String text) {
                    if (mine != run) return;
                    request = null;
                    references = AiAdvisorText.parseRoute(skill, text);
                    analyse(skill);
                }

                @Override
                public void onError(LuckgramAIError error) {
                    if (mine == run) failed(error);
                }
            });
            render();
        }

        /** Step two: the skill, the chosen references, the five steps. */
        private void analyse(AiAdvisorText.Skill skill) {
            status = LuckgramStrings.get("正在按狗头军师分析…", "Analysing…");
            final int mine = run;
            request = send(AiAdvisorText.request(skill, lines, note, myName(), inputLimit(), background(), references), new LuckgramAI.ChatListener() {
                @Override
                public void onDelta(String delta, String text) {
                    if (mine != run || text == null) return;
                    String now = LuckgramStrings.get("正在按狗头军师分析…已写 ", "Analysing… ")
                        + (text.length() / 50) * 50
                        + LuckgramStrings.get(" 字", " characters");
                    if (!now.equals(status)) {
                        status = now;
                        if (page == PAGE_ADVICE) render();
                    }
                }

                @Override
                public void onComplete(String text) {
                    if (mine != run) return;
                    request = null;
                    advice = AiAdvisorText.parse(text == null ? "" : text);
                    status = advice.isEmpty() ? LuckgramStrings.get("没有得到建议，请重新分析", "No advice. Please try again") : "";
                    if (advice.hasLearned) {
                        // The portrait grows with every analysis.
                        AiAdvisorText.Learned before = portrait.learned;
                        AiAdvisorText.learn(portrait, advice.learned, advice.change);
                        updated = !before.equals(portrait.learned);
                        persist();
                    }
                    render();
                }

                @Override
                public void onError(LuckgramAIError error) {
                    if (mine == run) failed(error);
                }
            });
            render();
        }
    }
}
