package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * 挂载表解析（纯 JVM）：API 19~23 拿不到 {@code StorageVolume} 列表时的退路之一。
 *
 * <p>覆盖 {@code /proc/mounts} 与 {@code mount} 命令两种格式、可移动卷白名单、
 * 以及「系统卷别扫」这条止损。
 */
public class MountTableTest {

    /** /proc/mounts 三列格式。 */
    @Test
    public void parsesProcMountsFormat() {
        assertEquals("/storage/udisk",
                MountTable.parseLine("/dev/block/vold/179:65 /storage/udisk vfat rw,dirsync 0 0"));
        assertEquals("/mnt/media_rw/1A2B-3C4D",
                MountTable.parseLine("/dev/block/vold/179:66 /mnt/media_rw/1A2B-3C4D exfat rw 0 0"));
    }

    /** mount 命令的 "dev on mnt type fs" 格式。 */
    @Test
    public void parsesMountCommandFormat() {
        assertEquals("/storage/udisk",
                MountTable.parseLine("/dev/block/vold/179:65 on /storage/udisk type vfat (rw,nosuid)"));
        assertEquals("/mnt/usb",
                MountTable.parseLine("/dev/sda1 on /mnt/usb type ntfs (rw)"));
    }

    /** 系统卷不认：tmpfs / proc / sysfs / cgroup 之类既没歌又费时。 */
    @Test
    public void rejectsSystemFilesystems() {
        assertNull(MountTable.parseLine("tmpfs /dev tmpfs rw 0 0"));
        assertNull(MountTable.parseLine("proc /proc proc rw 0 0"));
        assertNull(MountTable.parseLine("sysfs /sys sysfs rw 0 0"));
        assertNull(MountTable.parseLine("cgroup /sys/fs/cgroup cgroup rw 0 0"));
        assertNull(MountTable.parseLine("devpts /dev/pts devpts rw 0 0"));
    }

    /** 挂载点必须是绝对路径：{@code none} / 相对路径的条目一律丢掉。 */
    @Test
    public void rejectsNonAbsoluteMountPoints() {
        assertNull(MountTable.parseLine("none udisk vfat rw 0 0"));
        assertNull(MountTable.parseLine(""));
        assertNull(MountTable.parseLine(null));
        assertNull(MountTable.parseLine("   "));
        assertNull(MountTable.parseLine("只有一列"));
    }

    /** 多行输入：结果去重、保序、只留可搜歌的卷。 */
    @Test
    public void musicMountsDeduplicatesAndKeepsOrder() {
        String text = "rootfs / rootfs rw 0 0\n"
                + "/dev/block/vold/179:65 /storage/udisk vfat rw 0 0\n"
                + "/dev/block/vold/179:65 /storage/udisk vfat rw 0 0\n"
                + "/dev/block/vold/179:66 /storage/udisk2 vfat rw 0 0\n";
        List<String> found = MountTable.musicMounts(text);
        assertEquals(2, found.size());
        assertEquals("/storage/udisk", found.get(0));
        assertEquals("/storage/udisk2", found.get(1));
    }

    /** 空输入不炸，返回空表。 */
    @Test
    public void emptyInputGivesEmptyList() {
        assertTrue(MountTable.musicMounts(null).isEmpty());
        assertTrue(MountTable.musicMounts("").isEmpty());
    }

    /** 白名单覆盖 U 盘 / 移动硬盘 / 内置卡常见类型，大小写不敏感。 */
    @Test
    public void musicFilesystemWhitelist() {
        assertTrue(MountTable.isMusicFs("vfat"));
        assertTrue(MountTable.isMusicFs("VFAT"));
        assertTrue(MountTable.isMusicFs("exfat"));
        assertTrue(MountTable.isMusicFs("fuseblk"));
        assertTrue(MountTable.isMusicFs("ntfs"));
        assertTrue(MountTable.isMusicFs("iso9660"));
        assertTrue(MountTable.isMusicFs("udf"));
        assertTrue(MountTable.isMusicFs("sdcardfs"));
        assertTrue(MountTable.isMusicFs("ext4"));
        assertFalse(MountTable.isMusicFs("tmpfs"));
        assertFalse(MountTable.isMusicFs(null));
        assertFalse(MountTable.isMusicFs(""));
    }

    /** 末尾斜杠被削掉，与其它路径口径一致。 */
    @Test
    public void stripsTrailingSlash() {
        assertEquals("/storage/udisk",
                MountTable.parseLine("/dev/block/vold/179:65 /storage/udisk/ vfat rw 0 0"));
    }

    /** 白名单条目数被钉住：增删要连测试一起改，不许静默扩大扫描面。 */
    @Test
    public void whitelistSizeIsPinned() {
        assertEquals(12, MountTable.MUSIC_FS.length);
    }
}
