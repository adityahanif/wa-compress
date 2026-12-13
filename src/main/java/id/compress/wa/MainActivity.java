package id.compress.wa;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.effect.FrameDropEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Re-encode the video into a format close to what WhatsApp status compression produces
 * (720p, 30fps, H.264 ~8 Mbps, SDR). WA re-encodes anyway, so we hand it a high-quality 720p source:
 * at 3 Mbps phone hardware encoders smeared fine texture and motion before WA even saw it.
 */
public class MainActivity extends Activity {
    private static final int PICK = 1;
    private static final int SHORT_SIDE = 720;
    private static final int FPS = 30;
    private static final int BITRATE = 8_000_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ProgressHolder progress = new ProgressHolder();
    private Transformer transformer;
    private File out;
    private Uri saved;
    private TextView status;
    private ProgressBar bar;
    private Button pick, share;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // Android 15 draws edge-to-edge: keep content clear of the status and navigation bars
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(p + in.getSystemWindowInsetLeft(), p + in.getSystemWindowInsetTop(),
                    p + in.getSystemWindowInsetRight(), p + in.getSystemWindowInsetBottom());
            return in;
        });

        pick = new Button(this);
        pick.setText("Pick video");
        pick.setOnClickListener(v -> startActivityForResult(
                new Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), PICK));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);

        status = new TextView(this);
        status.setText("Pick a video to compress (720p, 30fps, ready for WA status).");
        status.setPadding(0, p / 2, 0, p / 2);

        share = new Button(this);
        share.setText("Share to WhatsApp");
        share.setEnabled(false);
        share.setOnClickListener(v -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND).setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, saved)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share to")));

        root.addView(pick);
        root.addView(bar);
        root.addView(status);
        root.addView(share);
        setContentView(root);

        Intent i = getIntent();
        if (b == null && Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) compress(u);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK && res == RESULT_OK && data != null && data.getData() != null) {
            compress(data.getData());
        }
    }

    private void compress(Uri src) {
        if (transformer != null) return;
        pick.setEnabled(false);
        share.setEnabled(false);
        bar.setProgress(0);
        status.setText("Compressing…");

        List<Effect> fx = new ArrayList<>();
        fx.add(FrameDropEffect.createDefaultFrameDropEffect(FPS));
        int height = targetHeight(src);
        if (height > 0) fx.add(Presentation.createForHeight(height)); // keeps aspect ratio

        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(src))
                .setEffects(new Effects(Collections.emptyList(), fx))
                .build();
        Composition comp = new Composition.Builder(new EditedMediaItemSequence(item))
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL) // HDR looks washed out on WA
                .build();

        out = new File(getCacheDir(), "compress.mp4");
        out.delete();
        transformer = new Transformer.Builder(this)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(this)
                        .setRequestedVideoEncoderSettings(
                                new VideoEncoderSettings.Builder().setBitrate(BITRATE).build())
                        .build())
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(Composition c, ExportResult r) {
                        done(null);
                    }

                    @Override
                    public void onError(Composition c, ExportResult r, ExportException e) {
                        done("Failed: " + e.getMessage());
                    }
                })
                .build();
        transformer.start(comp, out.getPath());
        handler.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (transformer == null) return;
            if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                bar.setProgress(progress.progress);
            }
            handler.postDelayed(this, 300);
        }
    };

    private void done(String error) {
        transformer = null;
        pick.setEnabled(true);
        if (error != null) {
            status.setText(error);
            return;
        }
        try {
            saved = saveToGallery(out);
            bar.setProgress(100);
            status.setText(String.format("Done: %.1f MB, saved to Movies/WA Compress.\n"
                    + "When posting a status, make sure the HD button is on.", out.length() / 1e6));
            share.setEnabled(true);
        } catch (Exception e) {
            status.setText("Failed to save: " + e.getMessage());
        } finally {
            out.delete();
        }
    }

    private Uri saveToGallery(File f) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, "WA_" + System.currentTimeMillis() + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/WA Compress");
        Uri dst = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (dst == null) throw new IllegalStateException("MediaStore rejected the file");
        try (OutputStream os = getContentResolver().openOutputStream(dst)) {
            Files.copy(f.toPath(), os);
        } catch (Exception e) {
            getContentResolver().delete(dst, null, null);
            throw e;
        }
        return dst;
    }

    /**
     * Output height that makes the shortest side 720 (portrait or landscape, rotation included);
     * 0 = leave the size alone (already small enough, or unreadable). Never upscales.
     */
    private int targetHeight(Uri src) {
        try (MediaMetadataRetriever r = new MediaMetadataRetriever()) {
            r.setDataSource(this, src);
            int w = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rot != null && Integer.parseInt(rot) % 180 != 0) { int t = w; w = h; h = t; }
            if (Math.min(w, h) <= SHORT_SIDE) return 0;
            return h <= w ? SHORT_SIDE : Math.round(SHORT_SIDE * (float) h / w / 2) * 2; // even
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    protected void onDestroy() {
        if (transformer != null) transformer.cancel();
        handler.removeCallbacks(tick);
        super.onDestroy();
    }
}
