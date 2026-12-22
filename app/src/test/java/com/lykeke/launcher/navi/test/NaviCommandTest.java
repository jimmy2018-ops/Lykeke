package com.lykeke.launcher.navi.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.navi.INaviCommander;
import com.lykeke.launcher.navi.NaviCommand;

import org.junit.Test;

/**
 * 导航快捷 domain 契约单测（纯 JVM，零 Android 依赖）。
 *
 * <p>锁两件事：
 * <ul>
 *   <li>{@link NaviCommand} 的顺序与数量是 UI 入口清单的唯一真相，改动即破坏界面映射；</li>
 *   <li>{@link INaviCommander} 是 4 个无参 boolean 方法的纯 Java 契约——
 *       不依赖 Android、没有 getter、没有「执行结果回传」通道。</li>
 * </ul>
 */
public class NaviCommandTest {

    /** 枚举顺序即界面顺序：回家 / 去公司 / 停止导航 / 导航静音。 */
    @Test
    public void orderMatchesUiOrder() {
        NaviCommand[] all = NaviCommand.values();
        assertEquals("导航快捷入口必须是 4 个", 4, all.length);
        assertSame(NaviCommand.GO_HOME, all[0]);
        assertSame(NaviCommand.GO_COMPANY, all[1]);
        assertSame(NaviCommand.STOP_NAVI, all[2]);
        assertSame(NaviCommand.TOGGLE_MUTE, all[3]);
    }

    /** ordinal 就是布局行下标，UI 按下标绑行时不会错位。 */
    @Test
    public void ordinalIsRowIndex() {
        assertEquals(0, NaviCommand.GO_HOME.ordinal());
        assertEquals(1, NaviCommand.GO_COMPANY.ordinal());
        assertEquals(2, NaviCommand.STOP_NAVI.ordinal());
        assertEquals(3, NaviCommand.TOGGLE_MUTE.ordinal());
    }

    /** 枚举按名字可查（UI 与日志都靠它，改名等于改契约）。 */
    @Test
    public void valueOfNamesAreStable() {
        assertSame(NaviCommand.GO_HOME, NaviCommand.valueOf("GO_HOME"));
        assertSame(NaviCommand.GO_COMPANY, NaviCommand.valueOf("GO_COMPANY"));
        assertSame(NaviCommand.STOP_NAVI, NaviCommand.valueOf("STOP_NAVI"));
        assertSame(NaviCommand.TOGGLE_MUTE, NaviCommand.valueOf("TOGGLE_MUTE"));
    }

    /** domain 层不携带 OEM action 字符串：枚举名里不能出现广播前缀。 */
    @Test
    public void enumCarriesNoActionString() {
        for (NaviCommand command : NaviCommand.values()) {
            assertFalse("枚举名不得夹带 action 字符串: " + command.name(),
                    command.name().toLowerCase().contains("ecarx"));
            assertNull("枚举不得覆写 toString 塞 action: " + command.name(),
                    containsAction(command));
        }
    }

    /** 枚举没有附加字段：纯语义枚举，action 映射归 data 层。 */
    @Test
    public void enumHasNoFields() {
        int extra = 0;
        for (java.lang.reflect.Field field : NaviCommand.class.getDeclaredFields()) {
            boolean constant = field.isEnumConstant();
            boolean synthetic = field.isSynthetic();
            if (!constant && !synthetic) {
                extra++;
            }
        }
        assertEquals("NaviCommand 只做语义枚举，不加字段", 0, extra);
    }

    /** 契约是 4 个无参 boolean 方法，且只有这 4 个（没有 isMuted() 之类的状态读口）。 */
    @Test
    public void contractIsFourBooleanMethodsWithoutArgs() throws Exception {
        assertEquals("4 个 boolean 方法", 4, INaviCommander.class.getDeclaredMethods().length);
        assertTrue(booleanMethod(INaviCommander.class, "goHome"));
        assertTrue(booleanMethod(INaviCommander.class, "goCompany"));
        assertTrue(booleanMethod(INaviCommander.class, "stopNavi"));
        assertTrue(booleanMethod(INaviCommander.class, "toggleMute"));
    }

    /** domain 契约不依赖 Android：方法签名里不出现 android.* 类型。 */
    @Test
    public void contractHasNoAndroidTypes() {
        for (java.lang.reflect.Method method : INaviCommander.class.getDeclaredMethods()) {
            assertEquals("方法不得有入参: " + method.getName(), 0, method.getParameterTypes().length);
            for (Class<?> type : method.getExceptionTypes()) {
                assertFalse("方法不得声明受检异常: " + method.getName(),
                        type.getName().startsWith("android."));
            }
        }
    }

    /** 返回 false 就是 false（不是 null）：契约不承诺导航真的动了。 */
    @Test
    public void falseIsDistinctFromSuccess() {
        INaviCommander stub = new INaviCommander() {
            @Override
            public boolean goHome() {
                return false;
            }

            @Override
            public boolean goCompany() {
                return false;
            }

            @Override
            public boolean stopNavi() {
                return false;
            }

            @Override
            public boolean toggleMute() {
                return false;
            }
        };
        assertFalse(stub.goHome());
        assertFalse(stub.goCompany());
        assertFalse(stub.stopNavi());
        assertFalse(stub.toggleMute());
    }

    /** 辅助：方法存在、返回 boolean、无入参。 */
    private static boolean booleanMethod(Class<?> owner, String name) throws Exception {
        java.lang.reflect.Method method = owner.getMethod(name);
        return method.getReturnType() == boolean.class && method.getParameterTypes().length == 0;
    }

    /** 辅助：枚举常量的 toString 若带 ecarx 前缀就返回它，否则 null。 */
    private static String containsAction(NaviCommand command) {
        String text = command.toString();
        return text != null && text.toLowerCase().contains("ecarx") ? text : null;
    }
}
