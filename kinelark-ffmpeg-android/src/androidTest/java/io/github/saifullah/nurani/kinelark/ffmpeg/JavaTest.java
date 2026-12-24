package io.github.saifullah.nurani.kinelark.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

/** An app in Java uses the module like this. */
@OptIn(markerClass = UnstableApi.class)
public class JavaTest {

    @Test
    public void worksFromJava() {
        assertTrue(FfmpegLibrary.isAvailable());
        assertTrue(FfmpegLibrary.supports(MimeTypes.VIDEO_H265));

        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ExoPlayer plain = new ExoPlayer.Builder(context).build();
            ExoPlayer player = new ExoPlayer.Builder(context, new FfmpegRenderersFactory(context)).build();
            // One more for video and one more for sound
            assertEquals(plain.getRendererCount() + 2, player.getRendererCount());
            assertEquals(C.TRACK_TYPE_VIDEO, player.getRendererType(1));
            plain.release();
            player.release();
        });
    }
}
