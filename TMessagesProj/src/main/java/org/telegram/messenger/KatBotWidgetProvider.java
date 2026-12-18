package org.telegram.messenger;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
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

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        super.onUpdate(context, appWidgetManager, appWidgetIds);
        ApplicationLoader.postInitApplication();
        for (int id : appWidgetIds) {
            updateWidget(context, appWidgetManager, id);
        }
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        updateWidget(context, appWidgetManager, appWidgetId);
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
            }
            NotificationCenter.getGlobalInstance().addObserver(delegate, NotificationCenter.didSetNewTheme);
            NotificationCenter.getGlobalInstance().addObserver(delegate, NotificationCenter.didSetNewWallpapper);
        });
    }

    private static void scheduleRefresh() {
        AndroidUtilities.cancelRunOnUIThread(refreshRunnable);
        AndroidUtilities.runOnUIThread(refreshRunnable, 800);
    }

    public static void refreshAll(Context context) {
        try {
            final AppWidgetManager manager = AppWidgetManager.getInstance(context);
            final int[] ids = manager.getAppWidgetIds(new ComponentName(context, KatBotWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            for (int id : ids) {
                updateWidget(context, manager, id);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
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
        rv.setTextColor(R.id.kat_widget_hint, Theme.getColor(Theme.key_chat_messagePanelHint));
        rv.setInt(R.id.kat_widget_mic_bg, "setColorFilter", Theme.getColor(Theme.key_chat_messagePanelVoiceBackground));
        rv.setInt(R.id.kat_widget_mic_icon, "setColorFilter", 0xFFFFFFFF);

        // The bot's name and photo
        final TLRPC.User bot = MessagesController.getInstance(account).getUser(KatDefaultChats.BOT_ID);
        rv.setTextViewText(R.id.kat_widget_title, bot != null ? UserObject.getUserName(bot) : "Kat");
        rv.setTextViewText(R.id.kat_widget_subtitle, LocaleController.getString(R.string.Bot));
        rv.setTextViewText(R.id.kat_widget_hint, LocaleController.getString(R.string.TypeMessage));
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
        final Intent service = new Intent(context, KatBotWidgetService.class);
        service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        service.setData(Uri.parse(service.toUri(Intent.URI_INTENT_SCHEME)));
        rv.setRemoteAdapter(R.id.kat_widget_list, service);
        rv.setEmptyView(R.id.kat_widget_list, R.id.kat_widget_empty);

        // Opening the chat: the header, the field, a message
        final PendingIntent open = PendingIntent.getActivity(context, 7100 + appWidgetId, openChat(context, account, 0), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        rv.setOnClickPendingIntent(R.id.kat_widget_header, open);
        final Intent typing = openChat(context, account, 0);
        typing.putExtra("kat_keyboard", true);   // (the field opens the chat ready to write: with the keyboard)
        rv.setOnClickPendingIntent(R.id.kat_widget_field, PendingIntent.getActivity(context, 7400 + appWidgetId, typing, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        final Intent template = new Intent(context, LaunchActivity.class);
        template.setAction("com.tmessages.openchat" + appWidgetId + "_" + Integer.MAX_VALUE);
        template.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        template.addCategory(Intent.CATEGORY_LAUNCHER);
        rv.setPendingIntentTemplate(R.id.kat_widget_list, PendingIntent.getActivity(context, 7200 + appWidgetId, template, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        // The microphone: a voice message from here
        final Intent voice = new Intent(context, KatWidgetVoiceActivity.class);
        voice.putExtra("currentAccount", account);
        voice.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        rv.setOnClickPendingIntent(R.id.kat_widget_mic, PendingIntent.getActivity(context, 7300 + appWidgetId, voice, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        manager.updateAppWidget(appWidgetId, rv);
        manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.kat_widget_list);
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
