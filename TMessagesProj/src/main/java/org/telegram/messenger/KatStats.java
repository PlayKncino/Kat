package org.telegram.messenger;

import android.graphics.Bitmap;
import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.utils.tlutils.TLKeyboardHelper;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.KatPeerInfoView;
import org.telegram.ui.Components.KatTopView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.regex.Pattern;

/**
 * Kat: @HeyKatAI's /mensajes. The bot doesn't count: this app does (KatMessageCounts), draws the picture and gives it to the
 * bot, which sends it to the group. It starts when the user sends the command (the totals), or presses the bot's button
 * under it, "kmcount", which is never sent to the bot: it asks first (by type). Typed from another app, the bot shows what it
 * counted itself. The same with /topmensajes (KatGroupTop, KatTopView) and its buttons of the periods, "kmtop", which count at
 * once; for that one the bot has nothing of its own. Meanwhile the bot's message says that it is being counted, so it is told if it can't be. The bot's side is its lib/km_stats.js.
 */
public class KatStats {

    // (as the bot reads its commands: its four prefixes, and this one's names in its lib/commands.js)
    private static final Pattern COMMAND = Pattern.compile("^[/.?;](my_?messages?|mis_?mensajes|mi_?mensaje|messages?|mensajes?)(@heykat(ai|ybot))?(\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOP_COMMAND = Pattern.compile("^[/.?;](top|top_?mensajes|top_?messages|topmensaje|topmessage|topmsgs?)(@heykat(ai|ybot))?(\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOP_BUTTON = Pattern.compile("^(?:kmtop (h24|d7|d30|d365|total)|topmessages (h24|d7|d30|d365|total|-) .*)$");
    private static final Pattern BUTTON = Pattern.compile("^kmcount k (-?\\d{1,20})$");

    private static final int TRIES = 6;

    private static final HashSet<String> working = new HashSet<>();   // (what is being counted, so it isn't asked twice)

    /** The user sent this message to a group: if it is the command, the totals are counted for the bot. UI thread. */
    public static void onSent(BaseFragment fragment, TLGen_Chat chat, TLRPC.Message message, int id) {
        if (chat == null || message == null || message.message == null || ChatObject.isChannelAndNotMegaGroup(chat)
            || KatBotAccount.is(fragment.getCurrentAccount()) || !COMMAND.matcher(message.message).find() && !TOP_COMMAND.matcher(message.message).find()) {
            return;
        }
        take(fragment, fragment.getCurrentAccount(), chat, message.date + " " + id, 0);
    }

    /** Tells the bot that this app will count; the command may get to the bot a little later than this, so it is asked a few times. */
    private static void take(BaseFragment fragment, int account, TLGen_Chat chat, String message, int tries) {
        KatWelcome.query(account, "kat:stats take " + KatRoleBadges.botChatId(chat) + " " + message, answer -> {
            if (answer != null && answer.optInt("ok") == 1 && answer.has("top")) {
                countTop(fragment, account, chat, answer);
            } else if (answer != null && answer.optInt("ok") == 1) {
                start(fragment, account, chat, answer, false, null);
            } else if (tries < TRIES && (answer == null || answer.optInt("again") == 1)) {
                AndroidUtilities.runOnUIThread(() -> take(fragment, account, chat, message, tries + 1), 500 + 300 * tries);
            }
        });
    }

    /** A button of @HeyKatAI that is for this app. → whether it was one (it isn't sent then). */
    public static boolean onButton(BaseFragment fragment, MessageObject message, TL_keyboard.KeyboardButtonProto button) {
        if (message == null || !TLKeyboardHelper.isType(button, TL_keyboard.TL_inlineButtonTypeCallback.class) || button.getData() == null || message.getFromChatId() != KatDefaultChats.BOT_ID) {
            return false;
        }
        final String data = new String(button.getData(), java.nio.charset.StandardCharsets.UTF_8);
        final java.util.regex.Matcher match = BUTTON.matcher(data), topMatch = TOP_BUTTON.matcher(data);
        final int account = fragment.getCurrentAccount();
        final TLGen_Chat chat = MessagesController.getInstance(account).getChat(-message.getDialogId());
        if (topMatch.matches() && chat != null) {
            final String period = topMatch.group(1) != null ? topMatch.group(1) : topMatch.group(2);
            onTopButton(fragment, account, chat, message, "-".equals(period) ? "d7" : period);
            return true;
        }
        if (!match.matches() || chat == null || fragment.getParentActivity() == null) {
            return false;
        }
        final long peer = Utilities.parseLong(match.group(1));
        final String key = chat.id + " " + peer;
        final KatMessageCounts counts = KatMessageCounts.of(account, chat, peer < -1000000000000L ? peer + 1000000000000L : peer);
        if (counts.isBusy()) {
            failBusy(fragment);
            return true;
        }
        if (working.contains(key)) {
            if (!counts.isCounting()) {
                counts.countKinds();   // (it was paused in their panel)
            }
            say(fragment, R.string.KatStatsWorking);
            return true;
        }
        if (KatPlan.isInfinite(account)) {
            ask(fragment, account, chat, message, peer, key);
            return true;
        }
        // (The types are only for those with infinite tokens: asked again, in case they got them now.)
        final boolean[] told = new boolean[1];
        final Runnable tell = () -> {
            if (told[0] || fragment.getParentActivity() == null) {
                return;
            }
            told[0] = true;
            if (KatPlan.isInfinite(account)) {
                ask(fragment, account, chat, message, peer, key);
                return;
            }
            fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
                .setTitle(LocaleController.getString(R.string.KatStatsByType))
                .setMessage(LocaleController.getString(R.string.KatCountInfinite))
                .setPositiveButton(LocaleController.getString(R.string.KatCountGetInfinite), (d, w) -> KatDefaultChats.openBotStore(account, fragment))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create());
        };
        KatPlan.refresh(account, tell);
        AndroidUtilities.runOnUIThread(tell, 2500);
        return true;
    }

    private static void onTopButton(BaseFragment fragment, int account, TLGen_Chat chat, MessageObject message, String period) {
        final String key = "top " + chat.id;
        if (working.contains(key)) {
            say(fragment, R.string.KatStatsWorking);
            return;
        }
        final KatGroupTop top = KatGroupTop.of(account, chat, KatGroupTop.periodOf(period));
        if (!top.isReady() && (KatGroupTop.isRunning() || KatMessageCounts.isAnyCounting())) {
            failBusy(fragment);
            return;
        }
        working.add(key);
        final long topic = ChatObject.isForum(chat) ? MessageObject.getTopicId(account, message.messageOwner, true) : 0;
        final int id = ChatObject.isChannel(chat) ? message.getId() : 0;
        KatWelcome.query(account, "kat:stats rank " + KatRoleBadges.botChatId(chat) + " " + period + " " + id + " " + (topic > 1 ? topic : 0), answer -> {
            working.remove(key);
            if (answer != null && answer.optInt("ok") == 1) {
                countTop(fragment, account, chat, answer);
            } else if (answer == null || answer.optInt("sent") != 1) {
                final String why = answer == null ? null : answer.optString("why", null);
                if (TextUtils.isEmpty(why)) {
                    fail(fragment, R.string.KatStatsFailed);
                } else if (canSay(fragment)) {
                    BulletinFactory.of(fragment).createErrorBulletin(why).show();
                }
            }
        });
    }

    /** `job`: what the bot said ({ t, top }). */
    private static void countTop(BaseFragment fragment, int account, TLGen_Chat chat, JSONObject job) {
        final String key = "top " + chat.id;
        if (KatGroupTop.periodOf(job.optString("top")) < 0 || !working.add(key)) {
            giveUp(account, job, "busy");
            return;
        }
        // (a period the group doesn't have gives the next one it has: KatGroupSpan; the bot is told which, and which it has)
        KatGroupSpan.get(account, chat, has -> {
            working.remove(key);
            countTop(fragment, account, chat, job, KatGroupSpan.fit(has, KatGroupTop.periodOf(job.optString("top"))), has);
        });
    }

    private static void countTop(BaseFragment fragment, int account, TLGen_Chat chat, JSONObject job, int period, boolean[] has) {
        final String key = "top " + chat.id;
        if (!working.add(key)) {
            giveUp(account, job, "busy");
            return;
        }
        final JSONObject more = new JSONObject();
        try {
            more.put("p", KatGroupTop.PERIODS[period]);
            if (has != null) {
                more.put("pp", KatGroupSpan.text(has));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        final KatGroupTop top = KatGroupTop.of(account, chat, period);
        final boolean[] ended = new boolean[1];
        final Runnable[] watcher = new Runnable[1];
        watcher[0] = () -> {
            final int problem = top.problem();
            if (ended[0] || problem == KatGroupTop.OK && !top.isReady()) {
                return;
            }
            ended[0] = true;
            AndroidUtilities.runOnUIThread(() -> {
                top.unwatch(watcher[0], false);
                if (problem != KatGroupTop.OK || top.rows.isEmpty()) {
                    working.remove(key);
                    giveUp(account, job, problem == KatGroupTop.BUSY ? "busy" : problem == KatGroupTop.LIMIT ? "limit" : problem == KatGroupTop.OK ? "empty" : "error");
                    fail(fragment, problem == KatGroupTop.BUSY ? R.string.KatCountBusy : problem == KatGroupTop.LIMIT ? R.string.KatTopLimit : problem == KatGroupTop.OK ? R.string.KatTopEmpty : R.string.KatStatsFailed);
                    return;
                }
                KatTopView.picture(top, picture -> send(fragment, account, job.optString("t"), top.total, picture, key, more));
            });
        };
        top.watch(watcher[0]);
        if (!ended[0] && job.optInt("wait") != 1) {
            say(fragment, R.string.KatStatsWorking);
        }
    }

    private static void ask(BaseFragment fragment, int account, TLGen_Chat chat, MessageObject message, long peer, String key) {
        final TLObject who = peerOf(account, peer);
        final String name = who == null ? "ID " + peer : who instanceof TLGen_User ? UserObject.getUserName((TLGen_User) who) : ((TLGen_Chat) who).title;
        fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
            .setTitle(LocaleController.getString(R.string.KatStatsByType))
            .setMessage(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatStatsByTypeText, name.replace("*", ""))))
            .setPositiveButton(LocaleController.getString(R.string.KatCountStart), (d, w) -> {
                if (!working.add(key)) {
                    return;
                }
                final long topic = ChatObject.isForum(chat) ? MessageObject.getTopicId(account, message.messageOwner, true) : 0;
                final int id = ChatObject.isChannel(chat) ? message.getId() : 0;   // (in small groups the bot knows it by another one)
                KatWelcome.query(account, "kat:stats press " + KatRoleBadges.botChatId(chat) + " " + peer + " " + id + " " + (topic > 1 ? topic : 0), answer -> {
                    if (answer != null && answer.optInt("ok") == 1) {
                        if (answer.optInt("wait") != 1) {
                            say(fragment, R.string.KatStatsWorking);
                        }
                        start(fragment, account, chat, answer, true, key);
                        return;
                    }
                    working.remove(key);
                    final String why = answer == null ? null : answer.optString("why", null);
                    if (TextUtils.isEmpty(why)) {
                        fail(fragment, R.string.KatStatsFailed);
                    } else if (canSay(fragment)) {
                        BulletinFactory.of(fragment).createErrorBulletin(why).show();
                    }
                });
            })
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create());
    }

    /** `job`: what the bot said ({ t, peer, user }). */
    private static void start(BaseFragment fragment, int account, TLGen_Chat chat, JSONObject job, boolean kinds, String key) {
        final long peer = Utilities.parseLong(job.optString("peer"));
        final String username = job.optString("user");
        final TLObject known = peerOf(account, peer);
        if (known != null && !(known instanceof TLGen_User && ((TLGen_User) known).min) || TextUtils.isEmpty(username)) {
            count(fragment, account, chat, job, known, kinds, key);
            return;
        }
        MessagesController.getInstance(account).getUserNameResolver().resolve(username, id -> AndroidUtilities.runOnUIThread(() -> count(fragment, account, chat, job, peerOf(account, peer), kinds, key)));
    }

    private static void count(BaseFragment fragment, int account, TLGen_Chat chat, JSONObject job, TLObject who, boolean kinds, String key) {
        if (who == null) {
            working.remove(key);
            giveUp(account, job, "error");
            fail(fragment, R.string.KatStatsFailed);
            return;
        }
        final TLGen_User user = who instanceof TLGen_User ? (TLGen_User) who : null;
        final KatMessageCounts counts = KatMessageCounts.of(account, chat, user != null ? user.id : -((TLGen_Chat) who).id);
        final boolean[] state = new boolean[2];   // (the types were started, it ended)
        final Runnable[] watcher = new Runnable[1];
        watcher[0] = () -> {
            if (state[1]) {
                return;
            }
            boolean ready = counts.hasPeriods();
            int problem = counts.isFailed() ? R.string.KatStatsFailed : 0;
            if (ready && kinds && !counts.isComplete() && problem == 0) {
                ready = false;
                if (!state[0]) {
                    if (counts.isBusy()) {
                        problem = R.string.KatCountBusy;
                    } else if (counts.isOverLimit()) {
                        problem = R.string.KatCountLimit;
                    } else {
                        state[0] = true;
                        AndroidUtilities.runOnUIThread(counts::countKinds);
                    }
                }
            }
            if (!ready && problem == 0) {
                return;
            }
            state[1] = true;
            final int failed = problem;
            AndroidUtilities.runOnUIThread(() -> {
                counts.unwatch(watcher[0]);
                if (failed != 0) {
                    working.remove(key);
                    giveUp(account, job, failed == R.string.KatCountBusy ? "busy" : "error");
                    fail(fragment, failed);
                    return;
                }
                KatPeerInfoView.draw(account, chat, user, user == null ? (TLGen_Chat) who : null, kinds, picture -> send(fragment, account, job.optString("t"), counts.get(KatMessageCounts.TOTAL), picture, key, null));
            });
        };
        counts.watch(watcher[0]);
    }

    /** Tells the bot that nothing will come of it: its message says that it is being counted. */
    private static void giveUp(int account, JSONObject job, String why) {
        giveUp(account, job.optString("t"), why);
    }

    private static void giveUp(int account, String job, String why) {
        KatWelcome.query(account, "kat:stats fail " + job + " " + why, answer -> {});
    }

    private static void send(BaseFragment fragment, int account, String job, int total, Bitmap picture, String key, JSONObject more) {
        Utilities.globalQueue.postRunnable(() -> {
            File file = null;
            if (picture != null) {
                file = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "kat_stats_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream stream = new FileOutputStream(file)) {
                    picture.compress(Bitmap.CompressFormat.JPEG, 93, stream);
                } catch (Exception e) {
                    FileLog.e(e);
                    file = null;
                }
                picture.recycle();
            }
            final File image = file;
            AndroidUtilities.runOnUIThread(() -> {
                if (image == null) {
                    working.remove(key);
                    giveUp(account, job, "error");
                    fail(fragment, R.string.KatStatsFailed);
                    return;
                }
                KatCard.giveToBot(account, image, job, total, more, ok -> {
                    working.remove(key);
                    image.delete();
                    if (!ok) {
                        giveUp(account, job, "error");
                        fail(fragment, R.string.KatStatsNotSent);
                    }
                });
            });
        });
    }

    /** A user or a chat by the id the bot gives. */
    private static TLObject peerOf(int account, long id) {
        final MessagesController controller = MessagesController.getInstance(account);
        return id > 0 ? controller.getUser(id) : controller.getChat(id < -1000000000000L ? -id - 1000000000000L : -id);
    }

    private static boolean canSay(BaseFragment fragment) {
        return fragment.getParentActivity() != null && !fragment.isPaused() && BulletinFactory.canShowBulletin(fragment);
    }

    private static void say(BaseFragment fragment, int text) {
        if (canSay(fragment)) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, LocaleController.getString(text)).show();
        }
    }

    private static void failBusy(BaseFragment fragment) {
        if (canSay(fragment)) {
            BulletinFactory.of(fragment).createErrorBulletin(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatCountBusy, KatMessageCounts.busyName()))).show();
        }
    }

    private static void fail(BaseFragment fragment, int text) {
        if (text == R.string.KatCountBusy) {
            failBusy(fragment);
            return;
        }
        if (canSay(fragment)) {
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(text)).show();
        }
    }
}
