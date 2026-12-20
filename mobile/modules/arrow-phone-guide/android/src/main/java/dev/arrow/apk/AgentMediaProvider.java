package dev.arrow.apk;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;

/** Grant only one opaque camera destination or one reviewed read-only JPEG. */
public final class AgentMediaProvider extends ContentProvider {
    private static Uri current;
    private static File capture;
    private static byte[] jpeg;
    private static long until;

    private static File directory(Context c) { return new File(c.getCacheDir(), "agent-camera"); }
    @Override public boolean onCreate() {
        File[] stale = directory(getContext()).listFiles();
        if (stale != null) for (File f : stale) f.delete();
        return true;
    }

    static synchronized Uri create(Context context, byte[] share) throws IOException {
        Context c = context.getApplicationContext();
        discard(c, current);
        if (share == null) {
            File dir = directory(c);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
            capture = File.createTempFile("shot-", ".jpg", dir);
        } else {
            jpeg = share;
        }
        Uri uri = new Uri.Builder().scheme("content").authority(c.getPackageName()+".agentmedia")
            .appendPath(UUID.randomUUID().toString()).build();
        current = uri;
        until = SystemClock.elapsedRealtime() + AgentMediaPolicy.REVIEW_MS;
        new Handler(Looper.getMainLooper()).postDelayed(() -> discard(c, uri), AgentMediaPolicy.REVIEW_MS);
        return uri;
    }

    private static boolean valid(Uri uri) {
        return current != null && current.equals(uri) && SystemClock.elapsedRealtime() < until;
    }

    static synchronized void discard(Context c, Uri uri) {
        if (current == null || !current.equals(uri)) return;
        current = null;
        jpeg = null;
        if (capture != null) capture.delete();
        capture = null;
        c.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    // Unlink before processing. Further camera opens are refused and only
    // the private stream is decoded. No original file is shared or saved.
    static synchronized InputStream consume(Context c, Uri uri) throws IOException {
        if (!valid(uri) || capture == null) throw new IOException();
        try { return new FileInputStream(capture); }
        finally { discard(c, uri); }
    }

    @Override public synchronized String getType(Uri uri) {
        synchronized (AgentMediaProvider.class) { return valid(uri) ? "image/jpeg" : null; }
    }
    @Override public Cursor query(Uri uri, String[] projection, String sel, String[] args, String sort) {
        synchronized (AgentMediaProvider.class) {
            if (!valid(uri)) throw new SecurityException("Expired");
            String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE} : projection;
            MatrixCursor result = new MatrixCursor(cols);
            Object[] row = new Object[cols.length];
            for (int i=0;i<cols.length;i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i]="Arrow.jpg";
                if (OpenableColumns.SIZE.equals(cols[i])) row[i]=jpeg==null?capture.length():jpeg.length;
            }
            result.addRow(row);
            return result;
        }
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        synchronized (AgentMediaProvider.class) {
            if (!valid(uri)) throw new FileNotFoundException();
            if (capture != null) return ParcelFileDescriptor.open(capture, ParcelFileDescriptor.parseMode(mode));
            if (!"r".equals(mode) || jpeg==null) throw new FileNotFoundException();
            return openPipeHelper(uri,"image/jpeg",null,jpeg,(fd,u,type,opts,bytes)->{
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) { out.write(bytes); }
                catch (IOException ignored) { /* Recipient closed the stream. */ }
            });
        }
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
