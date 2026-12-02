package site.hatchable.chatspace;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.content.pm.ServiceInfo;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Base64;

public class ScreenCaptureService extends Service {
    public interface FrameListener { void onFrame(String base64, int width, int height); }
    private static volatile FrameListener frameListener;
    private static volatile Runnable stoppedListener;
    public static final String EXTRA_RESULT_CODE = "projection_result_code";
    public static final String EXTRA_RESULT_DATA = "projection_result_data";
    private static final String CHANNEL = "chatspace_screen_capture";
    private static final int NOTIFICATION_ID = 73;

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread worker;
    private Handler handler;
    private long lastFrameAt;

    public static void setFrameListener(FrameListener listener) { frameListener = listener; }
    public static void setStoppedListener(Runnable listener) { stoppedListener = listener; }

    @Override
    public void onCreate() {
        super.onCreate();
        worker = new HandlerThread("ChatspaceScreenCapture");
        worker.start();
        handler = new Handler(worker.getLooper());
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if ("STOP".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        startAsForeground();
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        try {
            MediaProjectionManager manager =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = manager.getMediaProjection(resultCode, resultData);
            if (projection == null) throw new IllegalStateException("MediaProjection indisponível");
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { stopSelf(); }
            }, handler);
            DisplayMetrics metrics = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            wm.getDefaultDisplay().getRealMetrics(metrics);
            int width = metrics.widthPixels;
            int height = metrics.heightPixels;
            float scale = Math.min(1f, Math.min(1280f / width, 720f / height));
            int outWidth = Math.max(2, ((int) (width * scale)) & ~1);
            int outHeight = Math.max(2, ((int) (height * scale)) & ~1);
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            virtualDisplay = projection.createVirtualDisplay(
                    "Chatspace screen", width, height, metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(), null, handler);
            imageReader.setOnImageAvailableListener(reader -> publishFrame(reader, outWidth, outHeight), handler);
        } catch (Exception error) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void publishFrame(ImageReader reader, int outWidth, int outHeight) {
        Image image = null;
        Bitmap padded = null;
        Bitmap cropped = null;
        Bitmap scaled = null;
        try {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastFrameAt < 180) return;
            image = reader.acquireLatestImage();
            if (image == null) return;
            lastFrameAt = now;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int paddedWidth = rowStride / pixelStride;
            padded = Bitmap.createBitmap(paddedWidth, image.getHeight(), Bitmap.Config.ARGB_8888);
            padded.copyPixelsFromBuffer(buffer);
            cropped = Bitmap.createBitmap(padded, 0, 0, image.getWidth(), image.getHeight());
            scaled = Bitmap.createScaledBitmap(cropped, outWidth, outHeight, true);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 55, bytes);
            String encoded = Base64.getEncoder().encodeToString(bytes.toByteArray());
            FrameListener listener = frameListener;
            if (listener != null) listener.onFrame(encoded, outWidth, outHeight);
        } catch (Exception ignored) {
            // Drop a bad frame; the next frame can still be delivered.
        } finally {
            if (image != null) image.close();
            if (scaled != null && scaled != cropped) scaled.recycle();
            if (cropped != null && cropped != padded) cropped.recycle();
            if (padded != null) padded.recycle();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, "Compartilhamento de tela", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Indica quando o Chatspace está transmitindo a tela.");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void startAsForeground() {
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Chatspace compartilhando a tela")
                .setContentText("Sua tela está sendo transmitida na chamada.")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public void onDestroy() {
        if (virtualDisplay != null) virtualDisplay.release();
        if (imageReader != null) imageReader.close();
        if (projection != null) {
            try { projection.stop(); } catch (Exception ignored) { }
        }
        if (worker != null) worker.quitSafely();
        Runnable listener = stoppedListener;
        if (listener != null) listener.run();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}