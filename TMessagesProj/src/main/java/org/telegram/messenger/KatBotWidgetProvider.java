package org.telegram.messenger;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.graphics.drawable.Drawable;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.KatWidgetVoiceActivity;
import org.telegram.ui.LaunchActivity;

import java.io.File;

/**
 * Kat: a home screen widget with @HeyKatAI's chat, simplified (the owner's request, 2026-12-18): its messages, to
 * scroll; the text field opens the chat in the app; the microphone records and sends a voice message from the widget
 * (KatWidgetVoiceActivity). Resizable, in the app theme's colors.
 */
public class KatBotWidgetProvider extends AppWidgetProvider {

    private static boolean inited;
    private static final Runnable refreshRunnable = () -> refreshAll(ApplicationLoader.applicationContext);

    private static final String ACTION_SEND = "app.kat.widget.SEND";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_SEND.equals(intent.getAction())) {
            ApplicationLoader.postInitApplication();
            sendDraft(context, goAsync());
            return;
        }
        super.onReceive(context, intent);
    }

    // The send button: the field's text goes to @HeyKatAI without opening the app
    private static void sendDraft(Context context, PendingResult result) {
        final int account = account();
        AndroidUtilities.runOnUIThread(() -> {
            if (!UserConfig.getInstance(account).isClientActivated()) {
                return;
            }
            KatDefaultChats.withBot(account, bot -> {
                if (bot == null) {
                    return;   // (no connection yet: the text stays in the field)
                }
                final String text = takeDraft(context);   // (given once: a second tap finds nothing to send)
                if (!TextUtils.isEmpty(text)) {
                    SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(text, KatDefaultChats.BOT_ID));
                    KatBotWidgetJob.start(context);   // (awake until the answer comes, to show it)
                }
            });
        });
        // Android keeps the app awake meanwhile, for the message to leave the phone (it allows 10 seconds)
        AndroidUtilities.runOnUIThread(result::finish, 7000);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        super.onUpdate(context, appWidgetManager, appWidgetIds);
        ApplicationLoader.postInitApplication();
        // (awake until the messages are in)
        final PendingResult result = goAsync();
        refresh(context, appWidgetIds, result != null ? result::finish : null);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        ApplicationLoader.postInitApplication();
        refresh(context, new int[]{appWidgetId}, null);
    }

    /** The account whose chat is shown: the one in use. */
    static int account() {
        int account = UserConfig.selectedAccount;
        if (!UserConfig.getInstance(account).isClientActivated()) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    return a;
                }
            }
        }
        return account;
    }

    /** Follows the bot's chat (new, sent, edited, deleted messages) and the theme. */
    public static void init() {
        AndroidUtilities.runOnUIThread(() -> {
            if (inited) {
                return;
            }
            inited = true;
            final NotificationCenter.NotificationCenterDelegate delegate = (id, account, args) -> {
                // What @HeyKatAI is writing, live ("Thinking…", then its words if it sends them)
                if (id == NotificationCenter.botForumDraftUpdate) {
                    final BotForumHelper.BotForumTextDraftUpdateNotification update = (BotForumHelper.BotForumTextDraftUpdateNotification) args[0];
                    if (update.botUserId == KatDefaultChats.BOT_ID) {
                        KatBotWidgetFactory.draft = update.messageObject;
                        scheduleRefresh();
                    }
                    return;
                } else if (id == NotificationCenter.botForumDraftDelete) {
                    if (((BotForumHelper.BotForumTextDraftDeleteNotification) args[0]).botUserId == KatDefaultChats.BOT_ID) {
                        KatBotWidgetFactory.draft = null;
                        scheduleRefresh();
                    }
                    return;
                }
                if (id == NotificationCenter.didReceiveNewMessages && (Long) args[0] == KatDefaultChats.BOT_ID) {
                    KatBotWidgetFactory.draft = null;   // (the answer, or a new question: the draft is over)
                }
                if (id == NotificationCenter.didSetNewTheme || id == NotificationCenter.didSetNewWallpapper || id == NotificationCenter.messagesDeleted
                        || args.length > 0 && args[0] instanceof Long && (Long) args[0] == KatDefaultChats.BOT_ID
                        || id == NotificationCenter.messageReceivedByServer) {
                    scheduleRefresh();
                }
            };
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                final NotificationCenter center = NotificationCenter.getInstance(a);
                center.addObserver(delegate, NotificationCenter.didReceiveNewMessages);
                center.addObserver(delegate, NotificationCenter.messagesDeleted);
                center.addObserver(delegate, NotificationCenter.messageReceivedByServer);
                center.addObserver(delegate, NotificationCenter.replaceMessagesObjects);
                center.addObserver(delegate, NotificationCenter.botForumDraftUpdate);
                center.addObserver(delegate, NotificationCenter.botForumDraftDelete);
            }
            NotificationCenter.getGlobalInstance().addObserver(delegate, NotificationCenter.didSetNewTheme);
            NotificationCenter.getGlobalInstance().addObserver(delegate, NotificationCenter.didSetNewWallpapper);
            // Drawn again whenever the app starts: after a force stop or an update the launcher keeps an old copy whose
            // taps (the field, the mic) no longer work, and a dictated text could be missing from the field
            AndroidUtilities.runOnUIThread(refreshRunnable, 2000);
        });
    }

    private static boolean refreshScheduled;

    // (not put off by what keeps coming: a draft being written changes several times a second)
    private static void scheduleRefresh() {
        if (!refreshScheduled) {
            refreshScheduled = true;
            AndroidUtilities.runOnUIThread(() -> {
                refreshScheduled = false;
                refreshRunnable.run();
            }, 350);
        }
    }

    // The text dictated with the widget's microphone, kept in its field until the chat takes it (tapping the field)
    private static android.content.SharedPreferences draftPrefs(Context context) {
        return context.getSharedPreferences("kat_widget", Context.MODE_PRIVATE);
    }

    public static void addDraft(Context context, String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        final String old = draftPrefs(context).getString("draft", "");
        draftPrefs(context).edit().putString("draft", TextUtils.isEmpty(old) ? text.trim() : old + " " + text.trim()).apply();
        updateFields(context);
        refreshAll(context);
    }

    /** The dictated text, given once: the widget's field is empty again after it. */
    public static String takeDraft(Context context) {
        final String text = draftPrefs(context).getString("draft", "");
        if (!TextUtils.isEmpty(text)) {
            draftPrefs(context).edit().remove("draft").apply();
            updateFields(context);
            refreshAll(context);
        }
        return text;
    }

    public static void refreshAll(Context context) {
        try {
            final AppWidgetManager manager = AppWidgetManager.getInstance(context);
            final int[] ids = manager.getAppWidgetIds(new ComponentName(context, KatBotWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            refresh(context, ids, null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static final java.util.concurrent.ExecutorService loader = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicInteger loads = new java.util.concurrent.atomic.AtomicInteger();
    private static KatBotWidgetFactory factory;   // (only in the loader's thread)

    /**
     * Since Android 12 the messages go inside the widget's own update. Before, the launcher asks KatBotWidgetService
     * for them; newer Androids turn that into updates of their own which, coming late, bring back the previous widget
     * (the text already sent, again in the field).
     */
    private static void refresh(Context context, int[] ids, Runnable done) {
        final AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (android.os.Build.VERSION.SDK_INT < 31) {
            for (int id : ids) {
                updateWidget(context, manager, id, null);
                manager.notifyAppWidgetViewDataChanged(id, R.id.kat_widget_list);
            }
            if (done != null) {
                done.run();
            }
            return;
        }
        if (done == null && loads.get() > 1) {
            return;   // (one is waiting its turn already: it will bring everything)
        }
        loads.incrementAndGet();
        loader.execute(() -> {
            RemoteViews.RemoteCollectionItems items = null;
            try {
                if (factory == null) {
                    factory = new KatBotWidgetFactory(ApplicationLoader.applicationContext);
                }
                factory.onDataSetChanged();
                items = factory.items();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            loads.decrementAndGet();
            final RemoteViews.RemoteCollectionItems list = items;
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    if (list != null) {
                        for (int id : manager.getAppWidgetIds(new ComponentName(context, KatBotWidgetProvider.class))) {
                            updateWidget(context, manager, id, list);
                        }
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                if (done != null) {
                    done.run();
                }
            });
        });
    }

    // Only the field and its button, at once: the messages take a moment
    private static void updateFields(Context context) {
        try {
            final AppWidgetManager manager = AppWidgetManager.getInstance(context);
            for (int id : manager.getAppWidgetIds(new ComponentName(context, KatBotWidgetProvider.class))) {
                final RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget);
                field(context, rv, id, account());
                manager.partiallyUpdateAppWidget(id, rv);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void field(Context context, RemoteViews rv, int appWidgetId, int account) {
        final String draft = draftPrefs(context).getString("draft", "");
        rv.setTextColor(R.id.kat_widget_hint, Theme.getColor(TextUtils.isEmpty(draft) ? Theme.key_chat_messagePanelHint : Theme.key_chat_messagePanelText));
        rv.setInt(R.id.kat_widget_mic_bg, "setColorFilter", Theme.getColor(Theme.key_chat_messagePanelVoiceBackground));
        rv.setInt(R.id.kat_widget_mic_icon, "setColorFilter", 0xFFFFFFFF);
        // As in a chat: the microphone while the field is empty, the send button when it has text
        final boolean canSend = !TextUtils.isEmpty(draft);
        rv.setViewVisibility(R.id.kat_widget_mic_icon, canSend ? View.GONE : View.VISIBLE);
        rv.setViewVisibility(R.id.kat_widget_send_icon, canSend ? View.VISIBLE : View.GONE);
        rv.setContentDescription(R.id.kat_widget_mic, LocaleController.getString(canSend ? R.string.Send : R.string.KatBotWidgetSpeak));
        rv.setTextViewText(R.id.kat_widget_hint, TextUtils.isEmpty(draft) ? LocaleController.getString(R.string.TypeMessage) : draft);
        final Intent typing = openChat(context, account, 0);
        typing.putExtra("kat_keyboard", true);   // (the field opens the chat ready to write: with the keyboard)
        rv.setOnClickPendingIntent(R.id.kat_widget_field, PendingIntent.getActivity(context, 7400 + appWidgetId, typing, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        // The button: sends the field's text, or opens Android's voice typing if there's none
        if (canSend) {
            final Intent send = new Intent(context, KatBotWidgetProvider.class);
            send.setAction(ACTION_SEND);
            send.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            rv.setOnClickPendingIntent(R.id.kat_widget_mic, PendingIntent.getBroadcast(context, 7500 + appWidgetId, send, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            final Intent voice = new Intent(context, KatWidgetVoiceActivity.class);
            voice.putExtra("currentAccount", account);
            voice.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);   // (not "no history": it waits for the voice typing's answer)
            rv.setOnClickPendingIntent(R.id.kat_widget_mic, PendingIntent.getActivity(context, 7300 + appWidgetId, voice, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
    }

    /** `items`: the messages, or null if the launcher asks for them (before Android 12). */
    private static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId, Object items) {
        final int account = account();
        final RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.kat_bot_widget);

        // The theme's colors, and the chat's wallpaper behind (as in the app's chat)
        final int panel = Theme.getColor(Theme.key_chat_messagePanelBackground);
        rv.setInt(R.id.kat_widget_bg, "setColorFilter", Theme.getColor(Theme.key_windowBackgroundGray));
        final Bitmap wallpaper = wallpaper();
        if (wallpaper != null) {
            rv.setImageViewBitmap(R.id.kat_widget_wallpaper, wallpaper);
        }
        rv.setInt(R.id.kat_widget_header_bg, "setColorFilter", panel);
        rv.setTextColor(R.id.kat_widget_title, Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        rv.setTextColor(R.id.kat_widget_subtitle, Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        rv.setTextColor(R.id.kat_widget_empty, Theme.getColor(Theme.key_chat_serviceText));
        rv.setInt(R.id.kat_widget_field_bg, "setColorFilter", panel);
        field(context, rv, appWidgetId, account);

        // The bot's name and photo
        final TLRPC.User bot = MessagesController.getInstance(account).getUser(KatDefaultChats.BOT_ID);
        rv.setTextViewText(R.id.kat_widget_title, bot != null ? UserObject.getUserName(bot) : "Kat");
        rv.setTextViewText(R.id.kat_widget_subtitle, LocaleController.getString(R.string.Bot));
        rv.setTextViewText(R.id.kat_widget_empty, LocaleController.getString(R.string.KatBotWidgetEmpty));
        Bitmap avatar = null;
        if (bot != null && bot.photo != null && bot.photo.photo_small != null) {
            final File file = FileLoader.getInstance(account).getPathToAttach(bot.photo.photo_small, true);
            if (file.exists()) {
                avatar = BitmapFactory.decodeFile(file.getAbsolutePath());
            }
        }
        if (avatar != null) {
            rv.setImageViewBitmap(R.id.kat_widget_avatar, roundBitmap(avatar));
        } else {
            rv.setImageViewResource(R.id.kat_widget_avatar, R.mipmap.ic_launcher_round);
        }

        // The messages
        if (items != null && android.os.Build.VERSION.SDK_INT >= 31) {
            rv.setRemoteAdapter(R.id.kat_widget_list, (RemoteViews.RemoteCollectionItems) items);
        } else {
            final Intent service = new Intent(context, KatBotWidgetService.class);
            service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            service.setData(Uri.parse(service.toUri(Intent.URI_INTENT_SCHEME)));
            rv.setRemoteAdapter(R.id.kat_widget_list, service);
        }
        // (while they load, grey bubbles that pulse; then, if there are none, the text that says so)
        final boolean loading = KatBotWidgetFactory.loading;
        rv.setViewVisibility(loading ? R.id.kat_widget_empty : R.id.kat_widget_skeleton, View.GONE);
        rv.setEmptyView(R.id.kat_widget_list, loading ? R.id.kat_widget_skeleton : R.id.kat_widget_empty);

        // Opening the chat: the header, the field, a message
        final PendingIntent open = PendingIntent.getActivity(context, 7100 + appWidgetId, openChat(context, account, 0), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        rv.setOnClickPendingIntent(R.id.kat_widget_header, open);
        final Intent template = new Intent(context, LaunchActivity.class);
        template.setAction("com.tmessages.openchat" + appWidgetId + "_" + Integer.MAX_VALUE);
        template.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        template.addCategory(Intent.CATEGORY_LAUNCHER);
        rv.setPendingIntentTemplate(R.id.kat_widget_list, PendingIntent.getActivity(context, 7200 + appWidgetId, template, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));


        manager.updateAppWidget(appWidgetId, rv);
    }

    private static Drawable wallpaperOf;
    private static Bitmap wallpaperBitmap;

    // The chat's wallpaper (its colors, gradient and pattern), drawn once in a small picture: the launcher crops it.
    private static Bitmap wallpaper() {
        try {
            final Drawable drawable = Theme.getCachedWallpaperNonBlocking();
            if (drawable == null) {
                return wallpaperBitmap;
            }
            if (drawable != wallpaperOf || wallpaperBitmap == null) {
                final int w = 420, h = 560;
                final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                final android.graphics.Canvas c = new android.graphics.Canvas(b);
                final android.graphics.Rect old = new android.graphics.Rect(drawable.getBounds());
                if (drawable instanceof android.graphics.drawable.BitmapDrawable && ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap() != null) {
                    final Bitmap src = ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap();
                    final float scale = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
                    final int sw = (int) (src.getWidth() * scale), sh = (int) (src.getHeight() * scale);
                    drawable.setBounds((w - sw) / 2, (h - sh) / 2, (w + sw) / 2, (h + sh) / 2);
                } else {
                    drawable.setBounds(0, 0, w, h);
                }
                drawable.draw(c);
                drawable.setBounds(old);
                wallpaperOf = drawable;
                wallpaperBitmap = b;
            }
            return wallpaperBitmap;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    static Intent openChat(Context context, int account, int messageId) {
        final Intent intent = new Intent(context, LaunchActivity.class);
        intent.setAction("com.tmessages.openchat" + Math.random() + Integer.MAX_VALUE);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.putExtra("userId", KatDefaultChats.BOT_ID);
        intent.putExtra("currentAccount", account);
        if (messageId != 0) {
            intent.putExtra("message_id", messageId);
        }
        return intent;
    }

    private static Bitmap roundBitmap(Bitmap source) {
        final int size = Math.min(source.getWidth(), source.getHeight());
        final Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final android.graphics.Canvas canvas = new android.graphics.Canvas(out);
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new android.graphics.BitmapShader(source, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        return out;
    }
}
