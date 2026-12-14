package org.telegram.luckgram.advisor;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "关系军师" in the ✦ menu of the message field: reads the open chat and helps with the relationship
 * behind it. Sends the last 40 messages (speakers kept apart by sender id) and what is typed in the
 * field as a note with {@code task=chat}; the panel shows a reading, up to three replies that fill
 * the field (undoable, never sent), what to watch next, and a warning first when the chat shows
 * threats, coercion or money requests. With the memory switch on, one line per chat is kept on this
 * device and sent back next time. Same request and parsing as desktop (ai_advisor).
 */
public final class AiAdvisorFeature {

    private AiAdvisorFeature() {
    }

    private static final String PREFS_PREFIX = "luckgram_advisor_";
    private static final String KEY_MEMO = "m_";
    private static final String KEY_TIME = "t_";

    public static boolean isEnabled() {
        return LuckgramSettings.isEnabled(LuckgramFeatures.AI_ADVISOR);
    }

    public static boolean isMemoryEnabled() {
        return LuckgramSettings.isEnabled(LuckgramFeatures.AI_ADVISOR_MEMORY);
    }

    /** The registration line used by AiWritingFeatures. */
    public static AiWritingRegistry.MenuItem menuItem() {
        return new AiWritingRegistry.MenuItem("ai_advisor", "关系军师", "Relationship advisor", R.drawable.msg_contacts, AiAdvisorText.MENU_ORDER)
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
            String text = m.messageOwner.message;
            if (TextUtils.isEmpty(text)) {
                if (m.isPhoto()) text = LuckgramStrings.get("[图片]", "[Photo]");
                else if (m.isVoice()) text = LuckgramStrings.get("[语音]", "[Voice message]");
                else if (m.isVideo() || m.isRoundVideo()) text = LuckgramStrings.get("[视频]", "[Video]");
                else if (m.isSticker() || m.isAnimatedSticker()) text = LuckgramStrings.get("[贴纸]", "[Sticker]");
                else if (m.getDocument() != null) text = LuckgramStrings.get("[文件]", "[File]");
                else continue;
            }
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

    // ------------------------------------------------------------------ memory (this device only)

    private static SharedPreferences prefsFor(long selfId) {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_PREFIX + selfId, Context.MODE_PRIVATE);
    }

    private static SharedPreferences prefs(int account) {
        long selfId = UserConfig.getInstance(account).getClientUserId();
        return selfId == 0 ? null : prefsFor(selfId);
    }

    static String getMemo(int account, long peerId) {
        SharedPreferences p = prefs(account);
        if (p == null || peerId == 0 || !isMemoryEnabled()) return "";
        return p.getString(KEY_MEMO + peerId, "");
    }

    /** Saves the line for the chat, or removes it when blank; keeps the newest MAX_MEMOS chats. */
    static void setMemo(int account, long peerId, String text) {
        SharedPreferences p = prefs(account);
        if (p == null || peerId == 0) return;
        String value = AiAdvisorText.cleanMemo(text);
        SharedPreferences.Editor e = p.edit();
        if (value.isEmpty()) {
            e.remove(KEY_MEMO + peerId).remove(KEY_TIME + peerId).apply();
            return;
        }
        e.putString(KEY_MEMO + peerId, value).putLong(KEY_TIME + peerId, System.currentTimeMillis());
        Map<Long, Long> times = new HashMap<>();
        for (Map.Entry<String, ?> entry : p.getAll().entrySet()) {
            if (!entry.getKey().startsWith(KEY_TIME) || !(entry.getValue() instanceof Long)) continue;
            try {
                times.put(Long.parseLong(entry.getKey().substring(KEY_TIME.length())), (Long) entry.getValue());
            } catch (NumberFormatException ignore) {
            }
        }
        times.put(peerId, System.currentTimeMillis());
        for (long drop : AiAdvisorText.evict(times)) {
            e.remove(KEY_MEMO + drop).remove(KEY_TIME + drop);
        }
        e.apply();
    }

    /** Removes every saved line of the account. Called on logout and account deletion. */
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

    /** The memory switch: turning it off deletes the saved lines of every account. */
    public static void onMemoryToggled(Boolean enabled) {
        if (enabled != null && enabled) return;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) continue;
            wipeAccount(a, UserConfig.getInstance(a).getClientUserId());
        }
    }

    // ------------------------------------------------------------------ panel

    /** A ScrollView that grows with its content up to a limit, so the panel never covers the chat. */
    private static final class BoundedScroll extends ScrollView {
        BoundedScroll(Context ctx) {
            super(ctx);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(dp(260), MeasureSpec.AT_MOST));
        }
    }

    private static final class Panel {
        final AiWritingRegistry.Host host;
        final int account;
        /** The chat the panel was opened in: the saved line always belongs to it. */
        final long dialogId;
        final LinearLayout root;
        final LinearLayout list;
        final TextView status;
        final TextView alert;
        final TextView read;
        final TextView next;
        final TextView memo;
        final TextView again;
        final TextView undo;
        final TextView forget;
        LuckgramAI.Request request;
        /** The user's own text when the panel opened, sent as their note. */
        String note = "";

        Panel(AiWritingRegistry.Host host) {
            this.host = host;
            this.account = host.getCurrentAccount();
            this.dialogId = host.getDialogId();
            Context ctx = host.getContext();
            root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(4), dp(4), dp(4), dp(6));

            LinearLayout header = new LinearLayout(ctx);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = label(ctx, 14, Theme.key_windowBackgroundWhiteGrayText2);
            title.setText(LuckgramStrings.get("关系军师", "Relationship advisor"));
            title.setTypeface(AndroidUtilities.bold());
            title.setPadding(dp(10), 0, 0, 0);
            header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            forget = button(ctx, LuckgramStrings.get("忘记", "Forget"));
            forget.setVisibility(View.GONE);
            forget.setOnClickListener(v -> {
                setMemo(account, dialogId, "");
                showMemo("");
            });
            header.addView(forget);
            undo = button(ctx, LuckgramStrings.get("撤销", "Undo"));
            undo.setVisibility(View.GONE);
            undo.setOnClickListener(v -> {
                host.undo();
                undo.setVisibility(View.GONE);
            });
            header.addView(undo);
            again = button(ctx, LuckgramStrings.get("再看一次", "Try again"));
            again.setOnClickListener(v -> generate());
            header.addView(again);
            TextView close = button(ctx, "✕");
            close.setContentDescription(LuckgramStrings.get("关闭", "Close"));
            close.setOnClickListener(v -> {
                if (request != null) request.cancel();
                host.hidePanel(root);
            });
            header.addView(close);
            root.addView(header);

            LinearLayout body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            status = block(ctx, 14, Theme.key_windowBackgroundWhiteGrayText);
            body.addView(status);
            alert = block(ctx, 15, Theme.key_text_RedBold);
            body.addView(alert);
            read = block(ctx, 15, Theme.key_windowBackgroundWhiteBlackText);
            body.addView(read);
            list = new LinearLayout(ctx);
            list.setOrientation(LinearLayout.VERTICAL);
            body.addView(list);
            next = block(ctx, 13, Theme.key_windowBackgroundWhiteGrayText);
            body.addView(next);
            memo = block(ctx, 13, Theme.key_windowBackgroundWhiteGrayText);
            body.addView(memo);
            TextView about = block(ctx, 12, Theme.key_windowBackgroundWhiteGrayText);
            about.setText(LuckgramStrings.get(
                "AI 生成，可能有误。点一条建议会填进输入框，不会自动发送。先在输入框写下你的想法再打开，建议会更贴合。",
                "AI generated, may be wrong. Tapping a suggestion fills the field and never sends. Type what you want first for closer advice."));
            body.addView(about);
            ScrollView scroll = new BoundedScroll(ctx);
            scroll.addView(body);
            root.addView(scroll);
        }

        private TextView label(Context ctx, int size, int colorKey) {
            TextView t = new TextView(ctx);
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
            t.setTextColor(Theme.getColor(colorKey));
            return t;
        }

        private TextView block(Context ctx, int size, int colorKey) {
            TextView t = label(ctx, size, colorKey);
            t.setPadding(dp(10), dp(4), dp(10), dp(4));
            return t;
        }

        private TextView button(Context ctx, String text) {
            TextView t = label(ctx, 14, Theme.key_windowBackgroundWhiteBlueText);
            t.setText(text);
            t.setTypeface(AndroidUtilities.bold());
            t.setPadding(dp(10), dp(6), dp(10), dp(6));
            t.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            return t;
        }

        private void setBlock(TextView view, String text) {
            view.setText(text);
            view.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        }

        void showMemo(String text) {
            setBlock(memo, TextUtils.isEmpty(text) ? "" : LuckgramStrings.get("已记住：", "Remembered: ") + text);
            forget.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        }

        void show() {
            note = host.getText() == null ? "" : host.getText().toString();
            host.showPanel(root);
            generate();
        }

        void generate() {
            if (request != null) request.cancel();
            ChatActivity chat = host.getChatActivity();
            if (chat == null) return;
            list.removeAllViews();
            setBlock(alert, "");
            setBlock(read, "");
            setBlock(next, "");
            status.setVisibility(View.VISIBLE);
            status.setText(LuckgramStrings.get("正在看这段聊天…", "Reading the chat…"));
            again.setEnabled(false);
            final boolean memoryOn = isMemoryEnabled();
            String previous = getMemo(account, dialogId);
            showMemo(previous);
            int limit = (int) Math.min(Integer.MAX_VALUE, LuckgramSettings.remoteLong("ai.max_input_chars", 60000));
            String content = AiAdvisorText.request(lines(chat), note, LuckgramStrings.get("我", "Me"), limit, memoryOn, previous);
            request = LuckgramAI.getInstance().chat(chat.getParentActivity(), LuckgramAI.TASK_CHAT,
                Collections.singletonList(LuckgramAI.Message.user(content)), true, new LuckgramAI.ChatListener() {
                    @Override
                    public void onDelta(String delta, String text) {
                        showAdvice(AiAdvisorText.parse(text));
                    }

                    @Override
                    public void onComplete(String text) {
                        request = null;
                        again.setEnabled(true);
                        AiAdvisorText.Advice advice = AiAdvisorText.parse(text + "\n");
                        showAdvice(advice);
                        if (advice.isEmpty()) {
                            status.setVisibility(View.VISIBLE);
                            status.setText(LuckgramStrings.get("没有得到建议，请再试一次", "No advice. Please try again"));
                        } else {
                            status.setVisibility(View.GONE);
                        }
                        if (memoryOn && !advice.memo.isEmpty()) {
                            setMemo(account, dialogId, advice.memo);
                            showMemo(getMemo(account, dialogId));
                        }
                    }

                    @Override
                    public void onError(LuckgramAIError error) {
                        request = null;
                        again.setEnabled(true);
                        if (LuckgramAIError.CONSENT_DENIED.equals(error.code)) {
                            host.hidePanel(root);
                            return;
                        }
                        status.setVisibility(View.VISIBLE);
                        status.setText(error.getLocalizedMessage());
                    }
                });
        }

        void showAdvice(AiAdvisorText.Advice advice) {
            if (!advice.alert.isEmpty() || !advice.read.isEmpty()) status.setVisibility(View.GONE);
            setBlock(alert, advice.alert);
            setBlock(read, advice.read);
            setBlock(next, advice.next);
            Context ctx = host.getContext();
            for (int i = 0; i < advice.replies.size(); i++) {
                TextView row;
                if (i < list.getChildCount()) {
                    row = (TextView) list.getChildAt(i);
                } else {
                    row = label(ctx, 15, Theme.key_windowBackgroundWhiteBlueText);
                    row.setPadding(dp(12), dp(8), dp(12), dp(8));
                    row.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
                    list.addView(row);
                }
                final String text = advice.replies.get(i);
                row.setText(text);
                row.setOnClickListener(v -> {
                    // replaces the field (undoable), never sends
                    host.setText(text, undo.getVisibility() != View.VISIBLE);
                    undo.setVisibility(View.VISIBLE);
                });
            }
        }
    }
}
