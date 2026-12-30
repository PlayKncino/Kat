package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileRefController;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;

/** Kat: "Add to a pack": copies any sticker, also the ones of no pack, to a pack of the user or to a new one. */
public class KatStickerPacks {

    /** Telegram's limit for a pack of stickers. */
    private static final int MAX_STICKERS = 120;
    private static final String DEFAULT_EMOJI = "\uD83D\uDE00";

    public static boolean canAdd(TLRPC.Document document) {
        return document != null && document.id != 0 && document.access_hash != 0 && !(document instanceof TLRPC.TL_documentEmpty)
            && !MessageObject.isAnimatedEmoji(document) && !MessageObject.isMaskDocument(document)
            && (MessageObject.isStickerDocument(document) || MessageObject.isVideoStickerDocument(document) || MessageObject.isAnimatedStickerDocument(document, true));
    }

    /** @param parent where the sticker comes from (its message or its pack), to renew its reference if it has expired */
    public static void show(Activity activity, int account, TLRPC.Document document, Object parent, Theme.ResourcesProvider resourcesProvider) {
        if (activity == null || activity.isFinishing() || !canAdd(document)) {
            return;
        }
        new Sheet(activity, account, document, parent, resourcesProvider).show();
    }

    private static class Sheet extends BottomSheetWithRecyclerListView {

        private final TLRPC.Document document;
        private final Object parent;
        private final ArrayList<TLGen_StickerSetCovered> sets = new ArrayList<>();
        private final ArrayList<View> cells = new ArrayList<>();
        private final int account;
        private UniversalAdapter adapter;
        private boolean loading = true;

        Sheet(Context context, int account, TLRPC.Document document, Object parent, Theme.ResourcesProvider resourcesProvider) {
            super(context, null, false, false, false, ActionBarType.SLIDING, resourcesProvider);
            this.account = account;
            this.document = document;
            this.parent = parent;
            headerMoveTop = dp(12);
            actionBar.setTitle(getTitle());
            recyclerListView.setPadding(backgroundPaddingLeft, 0, backgroundPaddingLeft, AndroidUtilities.navigationBarHeight + dp(8));
            recyclerListView.setClipToPadding(false);

            final PackCell create = new PackCell(context, resourcesProvider);
            create.setNew();
            create.setOnClickListener(v -> StickersDialogs.showNameEditorDialog(null, resourcesProvider, getContext(), (name, whenDone) -> {
                final TLMethod_stickers_createStickerSet req = new TLMethod_stickers_createStickerSet();
                req.user_id = new TLGen_InputUser_inputUserSelf();
                req.title = name.toString();
                req.short_name = "";
                req.stickers.add(item());
                send(req, req.stickers.get(0), whenDone);
            }));
            cells.add(create);
            adapter.update(false);

            final TLMethod_messages_getMyStickers request = new TLMethod_messages_getMyStickers();
            request.limit = 100;
            load(request);
        }

        private void load(TLMethod_messages_getMyStickers request) {
            ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                boolean more = false;
                if (response instanceof TLGen_messages_MyStickers) {
                    final ArrayList<TLGen_StickerSetCovered> loaded = ((TLGen_messages_MyStickers) response).sets;
                    for (TLGen_StickerSetCovered covered : loaded) {
                        if (covered.set == null || covered.set.emojis || covered.set.masks || covered.set.count >= MAX_STICKERS) {
                            continue;
                        }
                        sets.add(covered);
                        final PackCell cell = new PackCell(getContext(), resourcesProvider);
                        cell.set(covered);
                        cell.setOnClickListener(v -> {
                            final TLMethod_stickers_addStickerToSet req = new TLMethod_stickers_addStickerToSet();
                            req.stickerset = MediaDataController.getInputStickerSet(covered.set);
                            req.sticker = item();
                            send(req, req.sticker, null);
                        });
                        cells.add(cell);
                    }
                    more = loaded.size() == request.limit;
                    if (more) {
                        request.offset_id = loaded.get(loaded.size() - 1).set.id;
                        load(request);
                    }
                }
                loading = more;
                adapter.update(true);
            }));
        }

        private TLRPC.TL_inputStickerSetItem item() {
            String emoji = MessageObject.findAnimatedEmojiEmoticon(document, DEFAULT_EMOJI, account);
            return MediaDataController.getInputStickerSetItem(document, TextUtils.isEmpty(emoji) ? DEFAULT_EMOJI : emoji);
        }

        private boolean sending;

        private void send(org.telegram.tgnet.TLMethod<?> req, TLRPC.TL_inputStickerSetItem item, Utilities.Callback<Boolean> whenDone) {
            if (sending) {
                return;
            }
            sending = true;
            final AlertDialog progress = new AlertDialog(getContext(), AlertDialog.ALERT_TYPE_SPINNER);
            progress.setCanCancel(false);
            if (whenDone == null) {
                progress.showDelayed(300);
            }
            send(req, item, true, (response, error) -> {
                sending = false;
                progress.dismiss();
                final boolean done = response instanceof TLRPC.TL_messages_stickerSet;
                if (whenDone != null) {
                    whenDone.run(done);
                }
                if (done) {
                    dismiss();
                    added((TLRPC.TL_messages_stickerSet) response);
                } else if (error != null && !"PACK_TITLE_INVALID".equals(error.text)) {
                    BulletinFactory.of(container, resourcesProvider).createErrorBulletin(errorText(error.text)).show();
                }
            });
        }

        private void send(org.telegram.tgnet.TLMethod<?> req, TLRPC.TL_inputStickerSetItem item, boolean retry, Utilities.Callback2<TLObject, TLRPC.TL_error> whenDone) {
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (retry && parent != null && error != null && FileRefController.isFileRefError(error.text)) {
                    // only to get a fresh reference: what is sent again is our request
                    final TLMethod_stickers_addStickerToSet fresh = new TLMethod_stickers_addStickerToSet();
                    fresh.sticker = item;
                    FileRefController.getInstance(account).requestReference(parent, fresh, (Runnable) () -> send(req, item, false, whenDone));
                    return;
                }
                whenDone.run(response, error);
            }));
        }

        private void added(TLRPC.TL_messages_stickerSet set) {
            final MediaDataController media = MediaDataController.getInstance(account);
            media.putStickerSet(set);
            if (!media.isStickerPackInstalled(set.set.id)) {
                media.toggleStickerSet(null, set, 2, null, false, false);
            }
            AndroidUtilities.runOnUIThread(() -> BulletinFactory.global().createEmojiBulletin(
                document,
                AndroidUtilities.replaceTags(LocaleController.formatString(R.string.KatStickerAddedToPack, set.set.title)),
                getString(R.string.KatStickerPackOpen),
                () -> {
                    final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                    if (fragment != null && fragment.getParentActivity() != null) {
                        fragment.showDialog(new StickersAlert(fragment.getParentActivity(), fragment, MediaDataController.getInputStickerSet(set.set), null, null, fragment.getResourceProvider(), false));
                    }
                }
            ).show(), 250);
        }

        private static String errorText(String code) {
            if ("STICKERS_TOO_MUCH".equals(code) || "STICKERPACK_STICKERS_TOO_MUCH".equals(code)) {
                return getString(R.string.KatStickerPackFull);
            }
            return BulletinFactory.errorText(code);
        }

        @Override
        protected CharSequence getTitle() {
            return getString(R.string.KatStickerAddToPack);
        }

        @Override
        protected RecyclerListView.SelectionAdapter createAdapter(RecyclerListView listView) {
            adapter = new UniversalAdapter(listView, getContext(), currentAccount, 0, false, this::fillItems, resourcesProvider);
            adapter.setApplyBackground(false);
            return adapter;
        }

        private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
            if (cells == null) { // (asked by the constructor of the sheet, before ours)
                return;
            }
            for (int i = 0; i < cells.size(); i++) {
                items.add(UItem.asCustom(i + 1, cells.get(i)));
            }
            if (loading) {
                items.add(UItem.asFlicker(1000, FlickerLoadingView.STICKERS_TYPE));
            }
        }
    }

    private static class PackCell extends LinearLayout {

        private final BackupImageView image;
        private final ImageView icon;
        private final TextView title, count;
        private final Theme.ResourcesProvider resourcesProvider;

        PackCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(20), dp(8), dp(20), dp(8));
            setMinimumHeight(dp(60));
            setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), Theme.RIPPLE_MASK_ALL));
            image = new BackupImageView(context);
            image.setAspectFit(true);
            addView(image, LayoutHelper.createLinear(40, 40));
            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setVisibility(GONE);
            addView(icon, LayoutHelper.createLinear(40, 40));
            final LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(VERTICAL);
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            count = new TextView(context);
            count.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            count.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider));
            texts.addView(count);
            addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 16, 0, 0, 0));
        }

        void setNew() {
            image.setVisibility(GONE);
            icon.setVisibility(VISIBLE);
            final int color = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
            icon.setImageResource(R.drawable.msg_addbot);
            icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            icon.setBackground(Theme.createCircleDrawable(dp(40), Theme.multAlpha(color, 0.12f)));
            title.setText(getString(R.string.KatStickerNewPack));
            title.setTextColor(color);
            title.setTypeface(AndroidUtilities.bold());
            count.setVisibility(GONE);
        }

        void set(TLGen_StickerSetCovered covered) {
            title.setText(covered.set.title);
            count.setText(LocaleController.formatPluralString("Stickers", covered.set.count));
            TLRPC.Document cover = covered.cover;
            if (cover == null && !covered.covers.isEmpty()) {
                cover = covered.covers.get(0);
            }
            if (cover != null) {
                final TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(cover.thumbs, 90);
                if (thumb != null) {
                    image.setImage(ImageLocation.getForDocument(thumb, cover), "40_40", "webp", null, covered);
                } else {
                    image.setImage(ImageLocation.getForDocument(cover), "40_40", (String) null, null, covered);
                }
            }
        }
    }
}
