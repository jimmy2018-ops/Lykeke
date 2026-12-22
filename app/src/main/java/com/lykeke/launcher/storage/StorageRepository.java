package com.lykeke.launcher.storage;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/**
 * 老车机即时落盘存储源。
 * 遵循车机断电防护原则：强制使用 editor.commit() 同步写入闪存，
 * 防止车机熄火瞬间断电导致配置丢失。
 */
public class StorageRepository {

    /**
     *
     * 指的是**界面上看得见的文案**（已全部改完）。本常量是内部存储标识，
     * 用户永远看不到它。
     *
     * <p><b>为什么不跟着改名</b>：改这个名字等于换掉整个 SharedPreferences 文件，
     * 车机上已有的设置（日夜档、壁纸、Dock 布局、按键映射……）全部读不到——
     * 用户升级一次就「所有设置变回出厂」，这是数据丢失，比名字不一致严重得多。
     * 要稳妥改名必须先写迁移（读旧文件→逐键复制→校验→再用新文件），
     * 而迁移本身有半成品窗口（熄火断电正好落在复制中途）。
     *
     * <p>结论：**留名，并在本注释里说明**，不拿用户设置去换一个看不见的名字。
     */
    private static final String PREF_NAME = "lynkco_tool_prefs";
    private static volatile StorageRepository instance;
    private final SharedPreferences prefs;

    public StorageRepository(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public static StorageRepository getInstance(Context context) {
        if (instance == null) {
            synchronized (StorageRepository.class) {
                if (instance == null) {
                    SharedPreferences sp = context.getApplicationContext()
                            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
                    instance = new StorageRepository(sp);
                }
            }
        }
        return instance;
    }

    public synchronized boolean putString(String key, String value) {
        if (key == null) {
            return false;
        }
        return prefs.edit().putString(key, value).commit();
    }

    /**
     * 一次事务里写多个键，只 {@code commit()} 一次。
     *
     * <p>为什么需要：熄火即断电的车机上，一次用户操作应当只对应一次闪存写入。
     * 一份配置拆成两个键（如磁贴串 + 行号串）时用单键接口写两次就是两次写盘，
     * 既慢又在两次写之间留下半更新的窗口。
     *
     * <p>值为 {@code null} 表示删除该键；key 为 {@code null} 的条目跳过。
     *
     * @param values 键值表，非 null 且非空
     * @return true 表示写盘成功
     */
    public synchronized boolean putStrings(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return false;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            if (entry.getValue() == null) {
                editor.remove(key);
            } else {
                editor.putString(key, entry.getValue());
            }
        }
        return editor.commit();
    }

    /**
     * 一次事务里写多个**不同类型**的键，只 {@code commit()} 一次。
     *
     * <p>与 {@link #putStrings} 同理，但值可以是字符串 / 布尔 / 整数 / 长整数。
     * 一组必须同时成立的键拆成多次写，断电落在中间就留下半截状态。
     *
     * @param values 键值表；值为 {@code null} 表示删除该键，key 为 {@code null} 的条目跳过
     * @return true 表示写盘成功
     */
    public synchronized boolean putAll(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return false;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            Object value = entry.getValue();
            if (value == null) {
                editor.remove(key);
            } else if (value instanceof Boolean) {
                editor.putBoolean(key, (Boolean) value);
            } else if (value instanceof Integer) {
                editor.putInt(key, (Integer) value);
            } else if (value instanceof Long) {
                editor.putLong(key, (Long) value);
            } else {
                editor.putString(key, value.toString());
            }
        }
        return editor.commit();
    }

    public synchronized String getString(String key, String defValue) {
        if (key == null) {
            return defValue;
        }
        return prefs.getString(key, defValue);
    }

    public synchronized boolean putInt(String key, int value) {
        if (key == null) {
            return false;
        }
        return prefs.edit().putInt(key, value).commit();
    }

    public synchronized int getInt(String key, int defValue) {
        if (key == null) {
            return defValue;
        }
        return prefs.getInt(key, defValue);
    }

    public synchronized boolean putBoolean(String key, boolean value) {
        if (key == null) {
            return false;
        }
        return prefs.edit().putBoolean(key, value).commit();
    }

    public synchronized boolean getBoolean(String key, boolean defValue) {
        if (key == null) {
            return defValue;
        }
        return prefs.getBoolean(key, defValue);
    }

    public synchronized boolean putLong(String key, long value) {
        if (key == null) {
            return false;
        }
        return prefs.edit().putLong(key, value).commit();
    }

    public synchronized long getLong(String key, long defValue) {
        if (key == null) {
            return defValue;
        }
        return prefs.getLong(key, defValue);
    }

    public synchronized boolean remove(String key) {
        if (key == null) {
            return false;
        }
        return prefs.edit().remove(key).commit();
    }

    /**
     *
     * <p><b>为什么需要</b>：按键映射是按「前缀 + 键码」逐键存的，设置页要反过来问
     * 「现在配了哪些键」。没有这条口子之前只有 {@code getInt(key)} 这种「拿已知键去查」，
     * 整张表无从遍历——用户配完的映射在设置页里看不见。
     *
     * <p><b>只读、不排序、不落盘</b>：返回键名清单（原样，含前缀）；顺序由
     * {@link SharedPreferences#getAll()} 的实现决定，调用方要顺序就自己排。
     * 前缀为 null 或空串时返回空清单，不把整个偏好文件倒出来。
     *
     * @param prefix 键名前缀，如 {@code "custom_key_action_"}
     * @return 匹配的键名，永不为 null
     */
    public synchronized java.util.List<String> keysWithPrefix(String prefix) {
        java.util.List<String> matched = new java.util.ArrayList<String>();
        if (prefix == null || prefix.isEmpty()) {
            return matched;
        }
        for (String key : prefs.getAll().keySet()) {
            if (key != null && key.startsWith(prefix)) {
                matched.add(key);
            }
        }
        return matched;
    }

    /**
     *
     * <p><b>为什么需要「全部」而不是再加一个前缀口</b>：恢复出厂设置要按一份**判据清单**
     * （{@code domain/FactoryResetPlan}）决定删哪些，而清单里既有整键名、也有 8 组前缀族。
     * 若给每个前缀族各调一次 {@link #keysWithPrefix}，等于把清单知识抄一份到数据层，
     * 以后加一族就漏一处。交出全量键名、由清单自己判「删不删」，判据仍只有一处。
     *
     * <p><b>只读、不排序、不落盘</b>：与 {@link #keysWithPrefix} 同口径；返回的是快照，
     * 调用方改动它不影响存储。顺序由 {@link SharedPreferences#getAll()} 的实现决定。
     *
     * @return 全部键名，永不为 null
     */
    public synchronized java.util.List<String> keys() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String key : prefs.getAll().keySet()) {
            if (key != null) {
                out.add(key);
            }
        }
        return out;
    }

    public synchronized boolean clear() {
        return prefs.edit().clear().commit();
    }
}
