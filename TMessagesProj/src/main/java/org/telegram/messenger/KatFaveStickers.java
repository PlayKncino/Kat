package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;

import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

/**
 * Kat: favorite stickers beyond Telegram's limit (5, or 10 with Premium). Telegram drops the oldest favorite when one
 * more is added; Kat keeps the dropped ones here, on this device only, and shows them after Telegram's own
 * ({@link MediaDataController#getRecentStickers} with TYPE_FAVE). Removing one from favorites removes it from here too.
 */
public class KatFaveStickers {

    private static final int MAX = 300;

    private static final ArrayList<TLRPC.Document>[] extras = new ArrayList[UserConfig.MAX_ACCOUNT_COUNT];

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("kat_fave_stickers", Context.MODE_PRIVATE);
    }

    /** The favorites kept by Kat, newest first (UI thread). */
    public static ArrayList<TLRPC.Document> get(int account) {
        if (extras[account] == null) {
            extras[account] = load(account);
        }
        return extras[account];
    }

    public static boolean contains(int account, long documentId) {
        for (TLRPC.Document d : get(account)) {
            if (d.id == documentId) {
                return true;
            }
        }
        return false;
    }

    /** Keeps a favorite that Telegram dropped. */
    public static void add(int account, TLRPC.Document document) {
        if (document == null || document instanceof TLRPC.TL_documentEmpty) {
            return;
        }
        final ArrayList<TLRPC.Document> list = get(account);
        removeFrom(list, document.id);
        list.add(0, document);
        while (list.size() > MAX) {
            list.remove(list.size() - 1);
        }
        save(account);
    }

    public static boolean remove(int account, long documentId) {
        if (removeFrom(get(account), documentId)) {
            save(account);
            return true;
        }
        return false;
    }

    private static boolean removeFrom(ArrayList<TLRPC.Document> list, long documentId) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == documentId) {
                list.remove(i);
                return true;
            }
        }
        return false;
    }

    private static void save(int account) {
        final StringBuilder text = new StringBuilder();
        for (TLRPC.Document d : get(account)) {
            try {
                final SerializedData data = new SerializedData(d.getObjectSize());
                d.serializeToStream(data);
                if (text.length() > 0) {
                    text.append(',');
                }
                text.append(Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP));
                data.cleanup();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        prefs().edit().putString("d" + account, text.toString()).apply();
    }

    private static ArrayList<TLRPC.Document> load(int account) {
        final ArrayList<TLRPC.Document> list = new ArrayList<>();
        final String text = prefs().getString("d" + account, null);
        if (TextUtils.isEmpty(text)) {
            return list;
        }
        for (String item : text.split(",")) {
            try {
                final SerializedData data = new SerializedData(Base64.decode(item, Base64.NO_WRAP));
                final TLRPC.Document d = TLRPC.Document.TLdeserialize(data, data.readInt32(false), false);
                data.cleanup();
                if (d != null && !(d instanceof TLRPC.TL_documentEmpty)) {
                    list.add(d);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return list;
    }
}
