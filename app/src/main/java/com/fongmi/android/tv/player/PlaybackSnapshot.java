package com.fongmi.android.tv.player;

import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;

import com.fongmi.android.tv.App;
import com.github.catvod.crawler.SpiderDebug;

import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public record PlaybackSnapshot(boolean released, String url, String key, MediaMetadata metadata, MediaMetadata playingMetadata,
                               long position, long duration, float speed, int state) {

    private static PlaybackSnapshot empty() {
        return new PlaybackSnapshot(true, "", "", MediaMetadata.EMPTY, MediaMetadata.EMPTY, 0, 0, 1, 1);
    }

    public static PlaybackSnapshot read(PlayerManager player, long timeoutMs) {
        if (player == null) return empty();
        if (Looper.myLooper() == Looper.getMainLooper()) return capture(player);
        FutureTask<PlaybackSnapshot> task = new FutureTask<>(() -> capture(player));
        App.post(task);
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            SpiderDebug.log(e.getCause());
        } catch (TimeoutException e) {
            return empty();
        } finally {
            task.cancel(false);
            App.removeCallbacks(task);
        }
        return empty();
    }

    public static PlaybackSnapshot capture(PlayerManager player) {
        if (player == null) return empty();
        String url = Objects.toString(player.getUrl(), "");
        String key = Objects.toString(player.getKey(), "");
        MediaMetadata metadata = player.getMetadata();
        if (metadata == null) metadata = MediaMetadata.EMPTY;
        if (player.isReleased()) return new PlaybackSnapshot(true, url, key, metadata, MediaMetadata.EMPTY, 0, 0, 1, 1);
        Player source = player.getPlayer();
        if (Looper.myLooper() != source.getApplicationLooper()) throw new IllegalStateException();
        boolean readable = source.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM);
        MediaItem item = readable ? source.getCurrentMediaItem() : null;
        MediaMetadata playingMetadata = item == null ? MediaMetadata.EMPTY : item.mediaMetadata;
        boolean timeshift = player.getTimeshift().isActive();
        long position = timeshift ? player.getPosition() : readable ? source.getCurrentPosition() : 0;
        long duration = timeshift || readable ? player.getDuration() : player.getOriginalDurationMs();
        return new PlaybackSnapshot(false, url, key, metadata, playingMetadata, position, duration, source.getPlaybackParameters().speed, state(source));
    }

    private static int state(Player player) {
        if (player.isPlaying()) return 3;
        int state = player.getPlaybackState();
        if (state == Player.STATE_BUFFERING) return 6;
        if (state == Player.STATE_READY) return 2;
        return 1;
    }
}
