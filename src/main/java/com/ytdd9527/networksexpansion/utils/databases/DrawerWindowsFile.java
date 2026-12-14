package com.ytdd9527.networksexpansion.utils.databases;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HexFormat;

/** Local NTFS operations for maintenance. Windows NIO does not supply a file key. */
final class DrawerWindowsFile {
    private static final int DRIVE_FIXED = 3;
    private static final int FILE_READ_ATTRIBUTES = 0x80;
    private static final int SHARE_READ_WRITE_DELETE = 1 | 2 | 4;
    private static final int OPEN_EXISTING = 3;
    private static final int FILE_FLAG_OPEN_REPARSE_POINT = 0x00200000;
    private static final int FILE_FLAG_BACKUP_SEMANTICS = 0x02000000;
    private static final int FILE_TYPE_DISK = 1;
    private static final int FILE_ATTRIBUTE_DIRECTORY = 0x10;
    private static final int FILE_ATTRIBUTE_DEVICE = 0x40;
    private static final int FILE_ATTRIBUTE_REPARSE_POINT = 0x400;
    private static final int MOVEFILE_WRITE_THROUGH = 8;

    private DrawerWindowsFile() { }

    private interface Kernel extends StdCallLibrary {
        Kernel API = Native.load("kernel32", Kernel.class);

        int GetDriveTypeW(WString root);
        Pointer CreateFileW(WString path, int access, int share, Pointer security,
                int disposition, int flags, Pointer template);
        int GetFileType(Pointer handle);
        int GetFileInformationByHandle(Pointer handle, Pointer info);
        int GetFinalPathNameByHandleW(Pointer handle, char[] path, int size, int flags);
        int GetVolumeInformationByHandleW(Pointer handle, Pointer label, int labelSize,
                Pointer serial, Pointer componentLength, Pointer flags, char[] filesystem, int size);
        int CloseHandle(Pointer handle);
        int MoveFileExW(WString source, WString target, int flags);
    }

    static boolean localNtfs(Path directory) throws IOException {
        try {
            Path real = directory.toRealPath();
            return real.getRoot() != null
                && Kernel.API.GetDriveTypeW(new WString(real.getRoot().toString())) == DRIVE_FIXED
                && "NTFS".equalsIgnoreCase(Files.getFileStore(real).type());
        } catch (RuntimeException | LinkageError failure) {
            throw new IOException("Windows drawer volume unavailable", failure);
        }
    }

    static Object identity(Path file) throws IOException {
        try {
            return key(file, false);
        } catch (RuntimeException | LinkageError failure) {
            throw new IOException("Windows drawer file identity unavailable", failure);
        }
    }

    /** Caller has forced and verified every file under a private staging directory. */
    static void publishBackup(Path temporaryDirectory, Path destination) throws IOException {
        try {
            WString from = localPath(temporaryDirectory);
            WString to = localPath(destination);
            Path parent = temporaryDirectory.getParent();
            if (parent == null || !parent.equals(destination.getParent()) || temporaryDirectory.equals(destination)
                    || !Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Expected a new sibling Networks Doctor backup directory");
            }
            String rootKey = key(parent, true);
            String sourceKey = key(temporaryDirectory, true);
            // Neither REPLACE_EXISTING nor COPY_ALLOWED. An uncertain move never triggers a retry or cleanup.
            if (Kernel.API.MoveFileExW(from, to, MOVEFILE_WRITE_THROUGH) == 0) {
                throw error("MoveFileExW");
            }
            if (!Files.notExists(temporaryDirectory, LinkOption.NOFOLLOW_LINKS)
                    || !rootKey.equals(key(parent, true)) || !sourceKey.equals(key(destination, true))) {
                throw new IOException("Windows drawer backup directory identity changed during publication");
            }
        } catch (RuntimeException | LinkageError failure) {
            throw new IOException("Windows drawer backup publication unavailable", failure);
        }
    }

    private static String key(Path path, boolean directory) throws IOException {
        WString name = localPath(path);
        if (!path.equals(path.toRealPath()) || !(directory
                ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Unexpected Windows drawer file type or alias");
        }
        int flags = FILE_FLAG_OPEN_REPARSE_POINT | (directory ? FILE_FLAG_BACKUP_SEMANTICS : 0);
        Pointer handle = Kernel.API.CreateFileW(name, FILE_READ_ATTRIBUTES, SHARE_READ_WRITE_DELETE,
                null, OPEN_EXISTING, flags, null);
        if (handle == null || Pointer.nativeValue(handle) == (Native.POINTER_SIZE == 4 ? 0xffffffffL : -1L)) {
            throw error("CreateFileW");
        }
        // BY_HANDLE_FILE_INFORMATION consists of 13 DWORDs, including three two-DWORD FILETIMEs.
        // The same offsets apply on Win32 and Win64. The 64-bit file index is insufficient on ReFS.
        try (Memory info = new Memory(52)) {
            if (Kernel.API.GetFileType(handle) != FILE_TYPE_DISK) {
                throw new IOException("Windows drawer handle is not a disk file");
            }
            // OPEN_REPARSE_POINT covers only the final component. A junction earlier in the path
            // can otherwise give the same database a different directory lease and sidecar names.
            char[] resolved = new char[name.length() + 1];
            int written = Kernel.API.GetFinalPathNameByHandleW(handle, resolved, resolved.length, 0);
            if (written == 0) throw error("GetFinalPathNameByHandleW");
            if (written != name.length() || !name.toString().equalsIgnoreCase(Native.toString(resolved))) {
                throw new IOException("Aliased Windows drawer path");
            }
            char[] filesystem = new char[261];
            if (Kernel.API.GetVolumeInformationByHandleW(handle, null, 0, null, null, null,
                    filesystem, filesystem.length) == 0) throw error("GetVolumeInformationByHandleW");
            if (!"NTFS".equalsIgnoreCase(Native.toString(filesystem))) {
                throw new IOException("Windows drawer identity requires local NTFS");
            }
            if (Kernel.API.GetFileInformationByHandle(handle, info) == 0) throw error("GetFileInformationByHandle");
            int attributes = info.getInt(0);
            int volume = info.getInt(28);
            int links = info.getInt(40);
            int high = info.getInt(44);
            int low = info.getInt(48);
            if ((attributes & (FILE_ATTRIBUTE_REPARSE_POINT | FILE_ATTRIBUTE_DEVICE)) != 0
                    || ((attributes & FILE_ATTRIBUTE_DIRECTORY) != 0) != directory
                    || links != 1 || volume == 0 || (high == 0 && low == 0)) {
                throw new IOException("Linked, ambiguous or unsupported Windows drawer file");
            }
            HexFormat hex = HexFormat.of();
            return "ntfs:" + hex.toHexDigits(volume) + ":" + hex.toHexDigits(high) + hex.toHexDigits(low);
        } finally {
            if (Kernel.API.CloseHandle(handle) == 0) throw error("CloseHandle");
        }
    }

    private static WString localPath(Path path) throws IOException {
        if (path == null || path.getFileSystem() != FileSystems.getDefault() || !path.isAbsolute()
                || !path.equals(path.normalize()) || path.getRoot() == null
                || !path.getRoot().toString().matches("[a-zA-Z]:\\\\")
                || Kernel.API.GetDriveTypeW(new WString(path.getRoot().toString())) != DRIVE_FIXED) {
            throw new IOException("Windows drawer requires an absolute local fixed-drive path");
        }
        for (Path part : path) {
            if (part.toString().endsWith(".") || part.toString().endsWith(" ")) {
                throw new IOException("Ambiguous Windows drawer path component");
            }
        }
        return new WString("\\\\?\\" + path);
    }

    private static IOException error(String operation) {
        return new IOException(operation + " failed for Networks drawer, Windows error " + Native.getLastError());
    }
}
