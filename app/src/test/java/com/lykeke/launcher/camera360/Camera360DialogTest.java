package com.lykeke.launcher.camera360;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.camera360.ICamera360Settings.Camera360Config;
import com.lykeke.launcher.ui.Camera360SettingsDraft;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>弹层里有什么</b>：<b>1 个 CheckBox（启用）+ 7 个 Spinner</b>：延时 / 按键触发视角 /
 * R 档视角 / 倒车视角 / D 档视角 / 雷达视角 / N·P 关。落盘键与取值见
 * {@link ICamera360Settings}（视角枚举 -1~9 + 延时 100/300/800）。
 *
 * <p><b>我们怎么落地</b>：不新造模型——弹层读写的就是既有 {@link ICamera360Settings}
 * 与 {@link Camera360SettingsDraft}，页面本身是 {@code ui/Camera360SettingsPage}
 * （全屏页弹层，由 {@code PageOverlay} 承载），入口是工具箱「360 环影」磁贴
 * （{@code ToolboxTiles.ID_CAMERA360_SETTINGS} → {@code R.id.btnCamera360Settings}）。
 *
 * <p><b>本案守的三件事</b>：①打开时草稿＝已落盘配置（不是出厂默认）；
 * ②改完保存只落盘一次、且逐字段写回契约（不写第二份存储）；
 * ③取消（不改就关）不落盘。全部跑在 JVM 上，{@link FakeSettings} 顶替闪存。
 */
public class Camera360DialogTest {

    private FakeSettings settings;

    @Before
    public void setUp() {
        settings = new FakeSettings();
    }

    // ------------------------------------------------------------ 1. 能开：草稿来自落盘值

    @Test
    public void openingTheDialogStartsFromWhatIsOnDiskNotFromFactoryDefaults() {
        settings.save(new Camera360Config(false, true, true, false, 800, false));

        Camera360SettingsDraft draft = Camera360SettingsDraft.from(settings.load());

        assertFalse("R 档开关必须是盘上那个 false，不能是出厂的 true",
                draft.autoTriggerEnabled());
        assertTrue("D 档开关要是盘上的 true", draft.openOnD());
        assertTrue("N·P 关要跟着盘走", draft.closeOnNp());
        assertEquals("延时档要落在 0.8 秒那一格", 800, draft.delayMs());
        assertTrue("草稿与盘上配置必须逐项一致（打开时不假装有改动）",
                draft.matches(settings.load()));
    }

    // ------------------------------------------------------------ 2. 能改：一次落盘，逐字段

    @Test
    public void savingTheDialogWritesEveryFieldOnceThroughTheContract() {
        settings.save(new Camera360Config(true, false, false, false, 300, false));
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(settings.load());

        draft.toggle(1);          // D 档开
        draft.toggle(3);          // 雷达开
        draft.selectDelayIndex(3);  // 1.5 秒
        int writesBefore = settings.saveCount;
        assertTrue("保存前不该已经落过盘", settings.save(draft.toConfig()));
        assertEquals("一次保存只写一次闪存（熄火即断电的车机不允许多次写入）",
                writesBefore + 1, settings.saveCount);

        Camera360Config onDisk = settings.load();
        assertTrue("R 档原样保留", onDisk.autoTriggerEnabled);
        assertTrue("D 档改成了开", onDisk.openOnD);
        assertTrue("雷达改成了开", onDisk.openOnRadar);
        assertEquals("延时改成了 1.5 秒那一档", 1500, onDisk.triggerDelayMs);
        assertTrue("草稿与刚写下的配置一致（弹层可以据此关掉）", draft.matches(onDisk));
    }

    @Test
    public void switchingTheTurnSignalToggleStillOnlyPersistsOnce() {
        settings.save(new Camera360Config(true, false, false, false, 300, false));
        int writesAfterSeed = settings.saveCount;     // 建场景那一次已写过一份基准配置
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(settings.load());

        draft.toggle(4);   // 转向灯开关：本机没有信号源，但用户意愿要能存

        assertEquals("改草稿不落盘", writesAfterSeed, settings.saveCount);
        settings.save(draft.toConfig());
        assertEquals("按保存才落盘，且只落一次", writesAfterSeed + 1, settings.saveCount);
        assertTrue("转向灯开关按用户的意愿存下来了（不可用不等于不许存）",
                settings.load().openOnTurnSignal);
    }

    // ------------------------------------------------------------ 3. 能关：不改就不写

    @Test
    public void closingWithoutEditingLeavesTheStoredConfigUntouched() {
        Camera360Config original = new Camera360Config(true, true, false, false, 800, false);
        settings.save(original);
        int writesAfterSeed = settings.saveCount;
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(settings.load());

        // 关掉弹层：只有「有改动」才该保存
        if (!draft.matches(settings.load())) {
            settings.save(draft.toConfig());
        }

        assertEquals("原样关闭不许写闪存", writesAfterSeed, settings.saveCount);
        assertSame("盘上那份配置一个字节都没换", original, settings.load());
    }

    // ------------------------------------------------------------ 4. 入口与落盘实现都是既有那份

    @Test
    public void theDialogIsReachableFromTheToolboxTile() {
        boolean found = false;
        for (String id : com.lykeke.launcher.domain.ToolboxTiles.ids()) {
            if ("camera360_settings".equals(id)) {
                found = true;
            }
        }
        assertTrue("工具箱必须有「360 环影」这块磁贴（camera360_settings）作为弹层入口", found);
    }

    @Test
    public void theDialogPersistsThroughTheExistingStoreNotASecondOne() throws Exception {
        Method create = Camera360SettingsStore.class.getMethod("create",
                android.content.Context.class);
        assertTrue("落盘必须仍走既有 Camera360SettingsStore.create(Context) → 契约实现，"
                        + "不许另起一份存储",
                ICamera360Settings.class.isAssignableFrom(create.getReturnType()));
        assertTrue("既有实现就是 Camera360SettingsStore 本身",
                ICamera360Settings.class.isAssignableFrom(Camera360SettingsStore.class));
    }

    /** 顶替闪存：记次数、不碰 Android。 */
    private static final class FakeSettings implements ICamera360Settings {
        private final Map<String, Object> disk = new HashMap<String, Object>();
        private int saveCount;

        @Override
        public Camera360Config load() {
            Object value = disk.get("config");
            return value instanceof Camera360Config ? (Camera360Config) value : factoryDefault();
        }

        @Override
        public boolean save(Camera360Config config) {
            saveCount++;
            disk.put("config", config);
            return true;
        }

        @Override
        public void clear() {
            disk.clear();
        }

        private static Camera360Config factoryDefault() {
            return new Camera360Config(true, false, false, false,
                    Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS, false);
        }
    }
}
