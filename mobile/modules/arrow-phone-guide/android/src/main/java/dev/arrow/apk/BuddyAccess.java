package dev.arrow.apk;

/** Runtime permissions, notification settings and global microphone privacy are independent. */
enum BuddyAccess {
    PERMISSION("Allow microphone and notification permissions"),
    NOTIFICATIONS("Turn on Arrow notifications"),
    CHANNEL("Enable the Arrow wake microphone notification channel"),
    MUTED("Turn on Microphone access in Quick Settings, then retry"),
    READY("");

    final String message;
    BuddyAccess(String message){this.message=message;}
    // Keeping an already visible tap target during global mic mute never grants recording.
    // Permission/channel loss still tears down the foreground owner.
    boolean mayKeepVisibleIdle(){return this==READY||this==MUTED;}
    static BuddyAccess check(boolean permissions,boolean notifications,boolean channel,boolean muted){
        if(!permissions)return PERMISSION;
        if(!notifications)return NOTIFICATIONS;
        if(!channel)return CHANNEL;
        return muted?MUTED:READY;
    }
}
