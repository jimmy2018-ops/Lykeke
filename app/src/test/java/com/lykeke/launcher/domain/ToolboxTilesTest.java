package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * <p>守四条：
 * ① 条数固定、id 唯一——装配层按 id 找控件，重复 id 会让两块磁贴抢同一个控件；
 * ② 三个资源 id 全部非 0——0 意味着 {@code titleRes} 之类写漏了，运行期会崩或显示空白；
 * ③ 清单不可被外部改动——它是「顺序即焦点顺序」的唯一真相来源；
 * ④ 能力门字段只用合法常量——拼错业务功能点会让磁贴永远置灰或永远可用。
 *
 * <p>不实例化任何 View，也不依赖 Robolectric。
 */
public class ToolboxTilesTest {

    /**
     * 出厂磁贴条数：与改版前页面上的功能入口一一对应。
     *
     *
     * <p>历次都是磁贴目录增删一项的<b>必然结果</b>，不是放宽判定——其余十余条断言
     * （id 唯一、资源非 0、清单不可改、能力门常量已登记）一条未动，仍逐条把关。
     *
     * ——它被放进既有的「系统设置」内容块里（{@code btnHomeGuide}），因为本轮红线明令
     * 不碰 {@code ui/ToolboxWiring}，新增磁贴必然要加一条装配绑定。功能本身完整可达
     * （{@code PageEntries} 直接绑按钮），磁贴目录因此一条未动。
     *
     * 这一块是<b>真新增磁贴</b>——{@code ui/ToolboxWiring} 的对照表同步加了第 23 条，
     * 两处条数由 {@code ToolboxWiringBindingTest} 互相对账。
     *
     * 它补的是「Android 6+ 新装没有悬浮窗授权，球与桌宠静默消失、界面上找不到开关」——
     * 磁贴目录与 {@code ToolboxWiring} 对照表同轮各加一条，条数仍由
     * {@code ToolboxWiringBindingTest} 互相对账。
     *
     * 由工程师 A 在域层那一笔里加进 {@code domain/ToolboxTiles}）——
     * 磁贴目录与 {@code ui/ToolboxWiring} 对照表同轮各加一条，两边条数仍互相咬住。
     *
     * 界面规范 §18 / ARCHITECTURE.md §2.24.8）。磁贴目录与 {@code ui/ToolboxWiring}
     * 两边条数仍由 {@code ToolboxWiringBindingTest} 互相对账。
     */
    private static final int EXPECTED_COUNT = 25;

    private static final int EXPECTED_HIDDEN_COUNT = 1;

    // ---------------- 1. 条数与唯一性 ----------------

    @Test
    public void catalogHasTheExpectedNumberOfTiles() {
        assertEquals(EXPECTED_COUNT, ToolboxTiles.all().size());
    }

    /** 隐藏磁贴仍在登记表里：{@code all()} 不含它，{@code hidden()} 只含它。 */
    @Test
    public void hiddenTileIsRegisteredButNotListed() {
        assertEquals(EXPECTED_HIDDEN_COUNT, ToolboxTiles.hidden().size());
        ToolboxTiles.Tile hidden = ToolboxTiles.hidden().get(0);
        assertEquals(ToolboxTiles.ID_VENDOR_PROBE, hidden.id);
        assertTrue("隐藏磁贴必须带 hidden 标记", hidden.hidden);
        assertEquals("隐藏磁贴不该出现在 all() 里", -1,
                ToolboxTiles.indexOf(ToolboxTiles.ID_VENDOR_PROBE));
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertFalse("all() 里混进了隐藏磁贴：" + tile.id, tile.hidden);
            assertFalse("接口侦察不该出现在 all() 里",
                    ToolboxTiles.ID_VENDOR_PROBE.equals(tile.id));
        }
    }

    /** 隐藏磁贴的资源与能力门仍然完整——它是被藏起来的，不是被删残的。 */
    @Test
    public void hiddenTileKeepsItsFullData() {
        ToolboxTiles.Tile hidden = ToolboxTiles.hidden().get(0);
        assertTrue("隐藏磁贴也得有标题资源", hidden.titleRes != 0);
        assertTrue("隐藏磁贴也得有状态资源", hidden.statusRes != 0);
        assertTrue("隐藏磁贴也得有图标资源", hidden.iconRes != 0);
        assertEquals("能力门常量不许跟着图标一起丢掉",
                FeatureFlags.FEATURE_VENDOR_PROBE, hidden.feature);
    }

    @Test
    public void everyTileHasAUniqueId() {
        Set<String> seen = new HashSet<String>();
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertNotNull("磁贴 id 不得为 null", tile.id);
            assertFalse("磁贴 id 不得为空串", tile.id.trim().isEmpty());
            assertTrue("磁贴 id 重复：" + tile.id, seen.add(tile.id));
        }
    }

    @Test
    public void idsArrayMatchesTheCatalog() {
        String[] ids = ToolboxTiles.ids();
        assertEquals(ToolboxTiles.all().size(), ids.length);
        for (int i = 0; i < ids.length; i++) {
            assertEquals(ToolboxTiles.all().get(i).id, ids[i]);
        }
    }

    // ---------------- 2. 资源 id 全部非 0 ----------------

    @Test
    public void everyTileHasANonZeroTitleRes() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("磁贴 " + tile.id + " 漏了标题资源", tile.titleRes != 0);
        }
    }

    @Test
    public void everyTileHasANonZeroStatusRes() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("磁贴 " + tile.id + " 漏了状态资源", tile.statusRes != 0);
        }
    }

    @Test
    public void everyTileHasANonZeroIconRes() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("磁贴 " + tile.id + " 漏了图标资源", tile.iconRes != 0);
        }
    }

    /** 三个资源 id 互不相同：一旦相同就是复制粘贴写错了行。 */
    @Test
    public void titleStatusAndIconAreDistinctResources() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("磁贴 " + tile.id + " 的标题与状态指向同一资源",
                    tile.titleRes != tile.statusRes);
            assertTrue("磁贴 " + tile.id + " 的标题与图标指向同一资源",
                    tile.titleRes != tile.iconRes);
            assertTrue("磁贴 " + tile.id + " 的状态与图标指向同一资源",
                    tile.statusRes != tile.iconRes);
        }
    }

    @Test
    public void iconsAreAllDistinctSoTilesStayRecognisable() {
        Set<Integer> icons = new HashSet<Integer>();
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("图标重复会让两块磁贴分不清：" + tile.id, icons.add(tile.iconRes));
        }
    }

    @Test
    public void statusTextsAreAllDistinct() {
        Set<Integer> statuses = new HashSet<Integer>();
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertTrue("一句话状态重复，两块磁贴看不出差别：" + tile.id,
                    statuses.add(tile.statusRes));
        }
    }

    // ---------------- 3. 清单不可改 ----------------

    @Test(expected = UnsupportedOperationException.class)
    public void catalogCannotBeMutatedByCallers() {
        ToolboxTiles.all().clear();
    }

    /** 隐藏清单同样是定稿表，调用方改不动。 */
    @Test(expected = UnsupportedOperationException.class)
    public void hiddenCatalogCannotBeMutatedByCallers() {
        ToolboxTiles.hidden().clear();
    }

    /** 连续两次 all() 必须是同一份顺序，装配与焦点遍历才能对得上。 */
    @Test
    public void catalogOrderIsStableAcrossCalls() {
        List<String> first = ids(ToolboxTiles.all());
        List<String> second = ids(ToolboxTiles.all());
        assertEquals(first, second);
    }

    // ---------------- 4. 能力门字段 ----------------

    @Test
    public void featureFieldIsEitherNoneOrARegisteredBusinessFeature() {
        Set<Integer> known = new HashSet<Integer>();
        for (int feature : FeatureFlags.businessFeatures()) {
            known.add(feature);
        }
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            if (tile.feature == ToolboxTiles.FEATURE_NONE) {
                continue;
            }
            assertTrue("磁贴 " + tile.id + " 的能力门常量没在 FeatureFlags 登记",
                    known.contains(tile.feature));
        }
    }

    @Test
    public void featureNoneIsNotARealBusinessFeature() {
        Set<Integer> known = new HashSet<Integer>();
        for (int feature : FeatureFlags.businessFeatures()) {
            known.add(feature);
        }
        assertFalse("FEATURE_NONE 不能与真实业务功能点撞值",
                known.contains(ToolboxTiles.FEATURE_NONE));
    }

    /**
     *
     * <p>守四条：① 在 {@code all()} 里找得到且不重复；② 能力门是已登记的
     * {@code FEATURE_AMBIENT_LIGHT} 且落在 {@code FEATURE_BASE}；③ 三个资源 id 非 0
     * 且互不相同；④ 图标不与其它磁贴撞（方向键走过去分不清）。
     */
    @Test
    public void ambientLightTileIsFullyRegistered() {
        int index = ToolboxTiles.indexOf(ToolboxTiles.ID_AMBIENT_LIGHT);
        assertTrue("氛围灯磁贴必须登记进 all() 且能被按 id 找到", index >= 0);

        ToolboxTiles.Tile tile = ToolboxTiles.all().get(index);
        assertEquals("ambient_light", tile.id);
        assertEquals("磁贴能力门必须落在已登记的业务功能点上",
                FeatureFlags.FEATURE_AMBIENT_LIGHT, tile.feature);
        assertEquals("FEATURE_AMBIENT_LIGHT 必须映射到 FEATURE_BASE",
                ICapabilityGate.FEATURE_BASE, FeatureFlags.capabilityOf(tile.feature));
        assertTrue("标题资源不得为 0", tile.titleRes != 0);
        assertTrue("状态资源不得为 0", tile.statusRes != 0);
        assertTrue("图标资源不得为 0", tile.iconRes != 0);
        assertTrue("标题与状态不得指向同一资源", tile.titleRes != tile.statusRes);
        assertFalse("隐藏磁贴不该出现在 all() 里", tile.hidden);

        int hits = 0;
        for (ToolboxTiles.Tile candidate : ToolboxTiles.all()) {
            if (ToolboxTiles.ID_AMBIENT_LIGHT.equals(candidate.id)) {
                hits++;
            }
            if (candidate != tile) {
                assertTrue("氛围灯图标不得与其它磁贴复用：" + candidate.id,
                        candidate.iconRes != tile.iconRes);
            }
        }
        assertEquals("氛围灯磁贴只能出现一次", 1, hits);
    }

    // ---------------- 5. 按 id 查找 ----------------

    @Test
    public void indexOfFindsEveryRegisteredTile() {
        List<ToolboxTiles.Tile> catalog = ToolboxTiles.all();
        for (int i = 0; i < catalog.size(); i++) {
            assertEquals(i, ToolboxTiles.indexOf(catalog.get(i).id));
        }
    }

    @Test
    public void indexOfReturnsMinusOneForUnknownOrNull() {
        assertEquals(-1, ToolboxTiles.indexOf(null));
        assertEquals(-1, ToolboxTiles.indexOf(""));
        assertEquals(-1, ToolboxTiles.indexOf("nope"));
        assertEquals(-1, ToolboxTiles.indexOf("WEATHER"));
    }

    // ---------------- 6. 纯数据类：零 android.view 依赖 ----------------

    /**
     * 派单红线：{@code ToolboxTiles} 不 import 任何 {@code android.view.*}。
     *
     * <p>用反射读 declared fields 的类型做不到（int/int 已经擦干净了），所以这条靠
     * 「本类能在纯 JVM 单测里跑起来」间接证明：JVM 上没有 android.jar 的实现，
     * 真碰了任何 View 类型这里就会 {@code NoClassDefFoundError}。
     * 这里补一条显式的编译期断言：清单里没有 View 类型的静态字段。
     */
    @Test
    public void catalogExposesNoViewTypedField() {
        for (Field field : ToolboxTiles.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            String type = field.getType().getName();
            assertFalse("磁贴目录不该依赖 android.view：" + field.getName() + " -> " + type,
                    type.startsWith("android."));
        }
    }

    private static List<String> ids(List<ToolboxTiles.Tile> catalog) {
        List<String> list = new ArrayList<String>(catalog.size());
        for (ToolboxTiles.Tile tile : catalog) {
            list.add(tile.id);
        }
        return list;
    }
}
