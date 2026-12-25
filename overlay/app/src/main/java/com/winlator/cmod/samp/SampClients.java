package com.winlator.cmod.samp;

import android.content.Context;

import com.winlator.cmod.core.FileUtils;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/**
 * SA-MP client versions.
 *
 * The version of a samp.dll is identified by its PE entry point, the same way
 * SA-MP plugins do it. A "client pack" is a copy of one version's client files
 * kept in app storage, so the user can switch the GTA folder between versions.
 */
public class SampClients {
    /** Files that make up a SA-MP client in the GTA folder. */
    public static final String[] CLIENT_FILES = {
        "samp.dll", "samp.exe", "samp.saa", "gtaweap3.ttf", "sampaux3.ttf",
        "sampgui.png", "rcon.exe", "samp_debug.exe", "bass.dll"
    };
    /** Folder with SA-MP models/maps; differs between versions (0.3.DL adds models). */
    public static final String CLIENT_DIR = "SAMP";

    public static String versionFromEntryPoint(long entry) {
        if (entry == 0x31DF13L) return "0.3.7-R1";
        if (entry == 0x3195DDL) return "0.3.7-R2";
        if (entry == 0xCC4D0L) return "0.3.7-R3";
        if (entry == 0xCBCB0L) return "0.3.7-R4";
        if (entry == 0xCBCD0L) return "0.3.7-R4-2";
        if (entry == 0xCBC90L) return "0.3.7-R5";
        if (entry == 0xFDB60L) return "0.3.DL-R1";
        return null;
    }

    /** Reads the PE entry point of a DLL, or -1. */
    public static long readEntryPoint(File dll) {
        if (!dll.isFile()) return -1;
        try (RandomAccessFile f = new RandomAccessFile(dll, "r")) {
            f.seek(0x3C);
            long peOffset = readU32(f);
            if (peOffset <= 0 || peOffset > f.length() - 0x40) return -1;
            f.seek(peOffset);
            if (readU32(f) != 0x4550) return -1; /* "PE\0\0" */
            f.seek(peOffset + 0x28);
            return readU32(f);
        }
        catch (Exception e) {
            return -1;
        }
    }

    private static long readU32(RandomAccessFile f) throws java.io.IOException {
        int b0 = f.read(), b1 = f.read(), b2 = f.read(), b3 = f.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new java.io.EOFException();
        return (b0 | (b1 << 8) | (b2 << 16) | ((long)b3 << 24)) & 0xFFFFFFFFL;
    }

    /** Human readable version of the client installed in a folder, or null if no samp.dll. */
    public static String detectVersion(File folder) {
        File dll = new File(folder, "samp.dll");
        if (!dll.isFile()) return null;
        long entry = readEntryPoint(dll);
        String v = versionFromEntryPoint(entry);
        if (v != null) return v;
        return "unknown-" + Long.toHexString(entry);
    }

    public static File getPacksDir(Context context) {
        File dir = new File(context.getFilesDir(), "samp_clients");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    /** Versions saved as client packs. */
    public static ArrayList<String> listPacks(Context context) {
        ArrayList<String> list = new ArrayList<>();
        File[] dirs = getPacksDir(context).listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                if (new File(d, "samp.dll").isFile()) list.add(d.getName());
            }
        }
        Collections.sort(list);
        return list;
    }

    /**
     * Copies the client files from a folder (a GTA folder or an extracted client)
     * into a pack named after the detected version. Returns the version or null.
     */
    public static String importPack(Context context, File source) {
        String version = detectVersion(source);
        if (version == null) return null;
        File dst = new File(getPacksDir(context), version);
        FileUtils.delete(dst);
        dst.mkdirs();
        for (String name : CLIENT_FILES) {
            File f = findCaseInsensitive(source, name);
            if (f != null && f.isFile()) FileUtils.copy(f, new File(dst, name));
        }
        File dir = findCaseInsensitive(source, CLIENT_DIR);
        if (dir != null && dir.isDirectory()) FileUtils.copy(dir, new File(dst, CLIENT_DIR));
        return new File(dst, "samp.dll").isFile() ? version : null;
    }

    /**
     * Installs a pack into the GTA folder. The client currently in the folder is
     * saved as a pack first (if it isn't saved yet), so nothing is lost.
     */
    public static boolean installPack(Context context, String version, File gtaDir) {
        File pack = new File(getPacksDir(context), version);
        if (!new File(pack, "samp.dll").isFile()) return false;

        String current = detectVersion(gtaDir);
        if (current != null && !current.equals(version) && !listPacks(context).contains(current)) {
            importPack(context, gtaDir);
        }

        for (String name : CLIENT_FILES) {
            File src = new File(pack, name);
            if (!src.isFile()) continue;
            File existing = findCaseInsensitive(gtaDir, name);
            File dst = existing != null ? existing : new File(gtaDir, name);
            if (!FileUtils.copy(src, dst)) return false;
        }
        File srcDir = new File(pack, CLIENT_DIR);
        if (srcDir.isDirectory()) {
            File existing = findCaseInsensitive(gtaDir, CLIENT_DIR);
            File dstDir = existing != null ? existing : new File(gtaDir, CLIENT_DIR);
            String[] names = srcDir.list();
            if (names != null) {
                for (String n : names) {
                    File e = findCaseInsensitive(dstDir, n);
                    if (!FileUtils.copy(new File(srcDir, n), e != null ? e : new File(dstDir, n))) return false;
                }
            }
        }
        return version.equals(detectVersion(gtaDir));
    }

    public static boolean removePack(Context context, String version) {
        return FileUtils.delete(new File(getPacksDir(context), version));
    }

    /** Windows is case-insensitive, Android isn't: find "SAMP" vs "samp" etc. */
    public static File findCaseInsensitive(File dir, String name) {
        File exact = new File(dir, name);
        if (exact.exists()) return exact;
        String[] names = dir.list();
        if (names == null) return null;
        for (String n : names) {
            if (n.equalsIgnoreCase(name)) return new File(dir, n);
        }
        return null;
    }

    public static boolean isGtaFolder(File dir) {
        return dir != null && findCaseInsensitive(dir, "gta_sa.exe") != null;
    }

    /** Current primary SA-MP target version for Castillo Client. */
    public static final String PRIORITY_VERSION = "0.3.DL-R1";

    /** Snapshot of gta_sa.exe and PC mod components (ASI, CLEO, SAMPFUNCS, MoonLoader). */
    public static class ModReport {
        public String gtaExeStatus = "missing";
        public String sampVersion;
        public boolean hasSampDir;
        public boolean hasDinput8;
        public boolean hasCleo4;
        public boolean hasCleo5;
        public boolean hasSampfuncs;
        public boolean hasMoonLoader;
        public boolean hasModLoader;

        public boolean hasAnyAsiMod() {
            return hasCleo4 || hasCleo5 || hasSampfuncs || hasMoonLoader || hasModLoader;
        }

        public String summaryLine() {
            ArrayList<String> mods = new ArrayList<>();
            if (hasDinput8) mods.add("ASI Loader (dinput8.dll)");
            if (hasCleo4) mods.add("CLEO 4");
            if (hasCleo5) mods.add("CLEO 5");
            if (hasSampfuncs) mods.add("SAMPFUNCS");
            if (hasMoonLoader) mods.add("MoonLoader");
            if (hasModLoader) mods.add("ModLoader");
            String modPart = mods.isEmpty() ? "none detected" : android.text.TextUtils.join(", ", mods);
            return "gta_sa.exe: " + gtaExeStatus + " | Mods: " + modPart;
        }

        public String warningLine() {
            if ("non-1.0-US".equals(gtaExeStatus)) {
                return "Warning: gta_sa.exe does not match 1.0 US. SA-MP and ASI/CLEO mods may crash.";
            }
            if (PRIORITY_VERSION.equals(sampVersion) && !hasSampDir) {
                return "Warning: SAMP folder is missing. 0.3.DL-R1 requires the SAMP folder for custom models.";
            }
            if (PRIORITY_VERSION.equals(sampVersion) && hasSampfuncs) {
                return "Warning: SAMPFUNCS 5.4.x is built for 0.3.7-R1 and may crash on 0.3.DL-R1.";
            }
            if (hasAnyAsiMod() && !hasDinput8) {
                return "Warning: ASI mods found, but dinput8.dll (ASI Loader) is missing.";
            }
            if (hasCleo5 && (hasSampfuncs || hasMoonLoader)) {
                return "Warning: CLEO 5 can conflict with SAMPFUNCS/MoonLoader. CLEO 4 is recommended.";
            }
            if (sampVersion != null && !PRIORITY_VERSION.equals(sampVersion)) {
                return "Note: Primary target is 0.3.DL-R1 (detected " + sampVersion + ").";
            }
            return null;
        }
    }

    public static ModReport inspectGtaFolder(File dir) {
        ModReport r = new ModReport();
        if (dir == null || !dir.isDirectory()) return r;
        File exe = findCaseInsensitive(dir, "gta_sa.exe");
        if (exe != null && exe.isFile()) {
            long entry = readEntryPoint(exe);
            long size = exe.length();
            boolean us10 = (entry == 0x424570L || entry == 0x4245B0L || (size >= 14380000L && size <= 14450000L));
            r.gtaExeStatus = us10 ? "1.0 US" : "non-1.0-US";
        }
        r.sampVersion = detectVersion(dir);
        r.hasSampDir = findCaseInsensitive(dir, CLIENT_DIR) != null;
        r.hasDinput8 = findCaseInsensitive(dir, "dinput8.dll") != null;
        r.hasCleo4 = findCaseInsensitive(dir, "cleo.asi") != null;
        r.hasCleo5 = findCaseInsensitive(dir, "cleo5.asi") != null;
        r.hasSampfuncs = findCaseInsensitive(dir, "SAMPFUNCS.asi") != null;
        r.hasMoonLoader = findCaseInsensitive(dir, "MoonLoader.asi") != null;
        r.hasModLoader = findCaseInsensitive(dir, "modloader.asi") != null;
        return r;
    }

    public static ArrayList<String> knownVersions() {
        return new ArrayList<>(Arrays.asList("0.3.DL-R1", "0.3.7-R1", "0.3.7-R2", "0.3.7-R3", "0.3.7-R4", "0.3.7-R4-2", "0.3.7-R5"));
    }
}
