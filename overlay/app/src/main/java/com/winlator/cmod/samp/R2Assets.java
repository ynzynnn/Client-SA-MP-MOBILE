package com.winlator.cmod.samp;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On-demand downloader for large open-source Winlator runtime archives
 * hosted on Cloudflare R2 (read-only public CDN URL, no secrets in app).
 */
public class R2Assets {
    public static final String BASE_URL = "https://cdn-castilloclient.septacloud.net/";

    public static final String IMAGEFS_FILE = "imagefs.tar.zst";
    public static final long IMAGEFS_SIZE = 193425249L;
    public static final String IMAGEFS_SHA256 = "7838756e6a05c91afff68f4bf12aa2780f815877753f8dd354e203e99b9caf8a";

    public static final String PROTON_FILE = "proton-9.0-arm64ec.tar.zst";
    public static final long PROTON_SIZE = 73570637L;
    public static final String PROTON_SHA256 = "5f9375640479a5b2c4c3998fda689bb5085febc8fcdb7b6998c79d925392991a";

    public interface ProgressListener {
        void onProgress(String fileName, int percent, long downloadedBytes, long totalBytes);
    }

    public static File getCacheDir(Context context) {
        File dir = new File(context.getFilesDir(), "r2_assets");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    public static boolean hasAsset(Context context, String assetName) {
        try (AssetFileDescriptor afd = context.getAssets().openFd(assetName)) {
            return afd.getLength() > 0;
        }
        catch (Exception e) {
            try (InputStream is = context.getAssets().open(assetName)) {
                return true;
            }
            catch (Exception ignored) {
                return false;
            }
        }
    }

    private static long expectedSizeFor(String name) {
        if (IMAGEFS_FILE.equals(name)) return IMAGEFS_SIZE;
        if (PROTON_FILE.equals(name)) return PROTON_SIZE;
        return -1;
    }

    public static File getCachedFile(Context context, String name) {
        File f = new File(getCacheDir(context), name);
        if (!f.isFile()) return null;
        long expected = expectedSizeFor(name);
        if (expected > 0 && f.length() != expected) return null;
        return f;
    }

    public static boolean needsDownload(Context context) {
        boolean needImageFs = !hasAsset(context, IMAGEFS_FILE) && getCachedFile(context, IMAGEFS_FILE) == null;
        boolean needProton = !hasAsset(context, PROTON_FILE) && getCachedFile(context, PROTON_FILE) == null;
        return needImageFs || needProton;
    }

    public static String downloadAll(Context context, AtomicBoolean cancelled, ProgressListener listener) {
        String err = downloadIfMissing(context, IMAGEFS_FILE, IMAGEFS_SIZE, IMAGEFS_SHA256, cancelled, listener);
        if (err != null) return err;
        return downloadIfMissing(context, PROTON_FILE, PROTON_SIZE, PROTON_SHA256, cancelled, listener);
    }

    private static String downloadIfMissing(Context context, String name, long expectedSize, String expectedSha256,
                                            AtomicBoolean cancelled, ProgressListener listener) {
        if (hasAsset(context, name) || getCachedFile(context, name) != null) return null;

        File dst = new File(getCacheDir(context), name);
        File tmp = new File(getCacheDir(context), name + ".part");
        if (tmp.exists()) tmp.delete();

        HttpURLConnection conn = null;
        try {
            URL url = new URL(BASE_URL + name);
            conn = (HttpURLConnection)url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                return "Server returned HTTP " + code + " for " + name;
            }
            long total = conn.getContentLengthLong() > 0 ? conn.getContentLengthLong() : expectedSize;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            long readTotal = 0;
            int lastPercent = -1;

            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(tmp)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled != null && cancelled.get()) {
                        tmp.delete();
                        return "Download cancelled";
                    }
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    readTotal += n;
                    if (listener != null && total > 0) {
                        int pct = (int)Math.min(100, (readTotal * 100L) / total);
                        if (pct != lastPercent) {
                            lastPercent = pct;
                            listener.onProgress(name, pct, readTotal, total);
                        }
                    }
                }
            }

            if (readTotal != expectedSize) {
                tmp.delete();
                return name + " size mismatch (got " + readTotal + ", expected " + expectedSize + ")";
            }
            String sha = toHex(md.digest());
            if (!expectedSha256.equalsIgnoreCase(sha)) {
                tmp.delete();
                return name + " checksum verification failed";
            }
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) {
                return "Could not save " + name;
            }
            return null;
        }
        catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            return "Download failed (" + name + "): " + e.getMessage();
        }
        finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
