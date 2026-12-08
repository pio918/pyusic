package com.pyusic.app.playback

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.pyusic.app.R

/** The system media notification with Pyusic's own previous / play-pause / next glyphs (`ic_np_*`) instead of the stock icons. */
class PyusicNotificationProvider(private val ctx: Context, notificationId: Int = DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID) :
    DefaultMediaNotificationProvider(
        ctx, { notificationId }, DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
        DefaultMediaNotificationProvider.DEFAULT_CHANNEL_NAME_RESOURCE_ID,
    ) {
    init { setSmallIcon(R.drawable.ic_stat_pyusic) }          // `>_`

    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        val out = ImmutableList.builder<CommandButton>()
        if (playerCommands.containsAny(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) {
            out.add(button(CommandButton.ICON_PREVIOUS, R.drawable.ic_np_prev, Player.COMMAND_SEEK_TO_PREVIOUS, R.string.player_previous_track))
        }
        if (playerCommands.contains(Player.COMMAND_PLAY_PAUSE)) {
            out.add(
                if (showPauseButton) button(CommandButton.ICON_PAUSE, R.drawable.ic_np_pause, Player.COMMAND_PLAY_PAUSE, R.string.player_pause)
                else button(CommandButton.ICON_PLAY, R.drawable.ic_np_play, Player.COMMAND_PLAY_PAUSE, R.string.player_play),
            )
        }
        if (playerCommands.containsAny(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) {
            out.add(button(CommandButton.ICON_NEXT, R.drawable.ic_np_next, Player.COMMAND_SEEK_TO_NEXT, R.string.player_next_track))
        }
        out.addAll(mediaButtonPreferences)
        return out.build()
    }

    private fun button(icon: Int, res: Int, command: Int, name: Int) =
        CommandButton.Builder(icon).setCustomIconResId(res).setPlayerCommand(command).setDisplayName(ctx.getString(name)).build()
}
