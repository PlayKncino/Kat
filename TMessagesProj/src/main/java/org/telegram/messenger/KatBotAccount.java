package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

/**
 * Kat: an account signed in with a bot's token (LoginActivity). Telegram gives bots neither their chats nor what was sent
 * before, nor lets them search: the chat list and the messages are the ones that arrive from then on, kept on this device.
 */
public class KatBotAccount {

    public static boolean is(int account) {
        final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        return user != null && user.bot;
    }

    /** The bot's id, which is the first part of its token; 0 if this isn't one. */
    public static long idOf(String token) {
        return token != null && token.matches("\\d{5,16}:[A-Za-z0-9_-]{20,80}") ? Utilities.parseLong(token.substring(0, token.indexOf(':'))) : 0;
    }
}
