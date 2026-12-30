package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TableRow;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.KatIdCell;

import java.text.DateFormat;
import java.util.Date;

/**
 * "Message details" in the menu of a message: who sent it, when, ids, forward and file data.
 * Everything comes from the message already on the device; nothing is requested from the server.
 */
public class KatMessageDetailsSheet extends BottomSheet {

    private final int account;
    private final TableView table;

    public KatMessageDetailsSheet(BaseFragment fragment, MessageObject message, Theme.ResourcesProvider resourcesProvider) {
        super(fragment.getParentActivity(), false, resourcesProvider);
        this.account = fragment.getCurrentAccount();

        final Context context = fragment.getParentActivity();
        table = new TableView(context, resourcesProvider);
        fill(message);

        final FrameLayout content = new FrameLayout(context);
        content.addView(table, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 16, 8, 16, 16));
        final ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.addView(content);

        setTitle(getString(R.string.KatMessageDetails), true);
        setCustomView(scrollView);
        fixNavigationBarKey(Theme.key_dialogBackground);
    }

    private void fill(MessageObject message) {
        final TLRPC.Message owner = message.messageOwner;
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        final long dialogId = message.getDialogId();

        long senderId = MessageObject.getPeerId(owner.from_id);
        if (senderId == 0) {
            // channel posts and old private messages come without an author
            senderId = message.isOut() && dialogId > 0 ? selfId : dialogId;
        }

        if (message.getId() > 0) {
            addCopyable(R.string.KatDetailsMessageId, String.valueOf(message.getId()));
        }
        if (!DialogObject.isEncryptedDialog(senderId)) {
            addPeer(R.string.KatDetailsSender, senderId);
            addCopyable(senderId > 0 ? R.string.KatDetailsUserId : R.string.KatDetailsSenderId, displayId(senderId));
        }
        if (!TextUtils.isEmpty(owner.post_author)) {
            addCopyable(R.string.KatDetailsSignature, owner.post_author);
        }
        if (!DialogObject.isEncryptedDialog(dialogId) && dialogId != senderId) {
            addCopyable(R.string.KatDetailsChatId, displayId(dialogId));
        }
        addDate(R.string.KatDetailsDate, owner.date);
        if (!owner.edit_hide) {
            addDate(R.string.KatDetailsEdited, owner.edit_date);
        }

        final TLGen_MessageFwdHeader forward = owner.fwd_from;
        if (forward != null) {
            final long originalId = MessageObject.getPeerId(forward.from_id);
            if (originalId != 0) {
                addPeer(R.string.KatDetailsForwardedFrom, originalId);
                addCopyable(R.string.KatDetailsOriginalId, displayId(originalId));
            } else if (!TextUtils.isEmpty(forward.from_name)) {
                addCopyable(R.string.KatDetailsForwardedFrom, forward.from_name);
            }
            addDate(R.string.KatDetailsOriginalDate, forward.date);
        }
        if (owner.reply_to != null && owner.reply_to.reply_to_msg_id > 0) {
            addCopyable(R.string.KatDetailsReplyTo, String.valueOf(owner.reply_to.reply_to_msg_id));
        }
        if (owner.via_bot_id != 0) {
            addPeer(R.string.KatDetailsViaBot, owner.via_bot_id);
        }
        if (owner.views > 0) {
            addCopyable(R.string.KatDetailsViews, LocaleController.formatNumber(owner.views, ' '));
        }
        if (owner.forwards > 0) {
            addCopyable(R.string.KatDetailsForwards, LocaleController.formatNumber(owner.forwards, ' '));
        }
        fillFile(message);
    }

    private void fillFile(MessageObject message) {
        final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        if (media == null || media instanceof TLRPC.TL_messageMediaWebPage) {
            return;
        }
        final TLRPC.Document document = message.getDocument();
        int dc = 0;
        if (document != null) {
            final String name = message.getDocumentName();
            if (!TextUtils.isEmpty(name)) {
                addCopyable(R.string.KatDetailsFile, name);
            }
            if (!TextUtils.isEmpty(document.mime_type)) {
                addCopyable(R.string.KatDetailsFileType, document.mime_type);
            }
            dc = document.dc_id;
            int width = 0, height = 0;
            for (TLRPC.DocumentAttribute attribute : document.attributes) {
                if (attribute.w > 0 && attribute.h > 0) {
                    width = attribute.w;
                    height = attribute.h;
                }
            }
            addResolution(width, height);
            final int duration = (int) Math.round(message.getDuration());
            if (duration > 0) {
                addCopyable(R.string.KatDetailsDuration, AndroidUtilities.formatShortDuration(duration));
            }
        } else if (media.photo != null) {
            dc = media.photo.dc_id;
            int width = 0, height = 0;
            for (TLRPC.PhotoSize size : media.photo.sizes) {
                if (size.w > width) {
                    width = size.w;
                    height = size.h;
                }
            }
            addResolution(width, height);
        } else {
            return;
        }
        final long size = message.getSize();
        if (size > 0) {
            addCopyable(R.string.KatDetailsFileSize, AndroidUtilities.formatFileSize(size));
        }
        if (dc > 0) {
            addCopyable(R.string.KatDetailsFileDc, "DC " + dc);
        }
    }

    private void addResolution(int width, int height) {
        if (width > 0 && height > 0) {
            addCopyable(R.string.KatDetailsResolution, width + " × " + height);
        }
    }

    private void addDate(int title, int date) {
        if (date > 0) {
            addCopyable(title, DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM, DateFormat.MEDIUM, LocaleController.getInstance().getCurrentLocale()
            ).format(new Date(date * 1000L)));
        }
    }

    private void addPeer(int title, long dialogId) {
        final String name = DialogObject.getName(account, dialogId);
        final Runnable copy = () -> copy(name);
        final TableRow row = table.addRowUser(getString(title), account, dialogId, copy);
        if (row != null) {
            row.setOnClickListener(v -> copy.run());
        }
    }

    /** Every value in the sheet is copied when its row is tapped. */
    private void addCopyable(int title, String value) {
        table.addRow(getString(title), value).setOnClickListener(v -> copy(value));
    }

    private void copy(String value) {
        if (!TextUtils.isEmpty(value) && AndroidUtilities.addToClipboard(value) && topBulletinContainer != null) {
            getBulletinFactory().createKatCopyBulletin().show();
        }
    }

    private String displayId(long dialogId) {
        if (dialogId > 0) {
            return String.valueOf(dialogId);
        }
        final TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        return String.valueOf(chat != null ? KatIdCell.getDisplayId(0, chat) : dialogId);
    }
}
