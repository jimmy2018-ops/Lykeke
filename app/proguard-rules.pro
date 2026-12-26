# ── 基础：不混淆，只做 shrinking（tree shaking）────────────────────────────────
# 保留符号名方便车机侧堆栈回溯；后续如需混淆删除此行并补全所有反射 keep 规则
-dontobfuscate

# ── 属性：Gson TypeToken 泛型解析、注解处理器、匿名类保留 ──────────────────────
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod,InnerClasses

# ── Gson 序列化模型：AppItem ───────────────────────────────────────────────────
# LauncherManager 通过 TypeToken<List<AppItem>> 进行 fromJson/toJson；
# Gson 经 UnsafeAllocator 绕过构造器直接反射读写私有字段，必须保留字段与构造器。
-keepclassmembers class com.lykeke.launcher.desktop.AppItem {
    <fields>;
    <init>(...);
}

# ── 内部反射访问：KeyPrefixedStore ───────────────────────────────────────────
# AmbientLightPrefsImpl.java:127 通过 getDeclaredField("delegate") 访问本类字段，
# shrinking 可能将未被静态路径使用的字段剪除，显式保留。
-keepclassmembers class com.lykeke.launcher.domain.KeyPrefixedStore {
    <fields>;
}

# ── 枚举 ───────────────────────────────────────────────────────────────────────
# values()/valueOf() 经常被反射或 switch 语句依赖，AGP 默认规则已涵盖但显式更稳健
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ── 自定义 View ───────────────────────────────────────────────────────────────
# XML 布局通过反射三构造器实例化，AAPT2 自动生成 keep 规则，此处显式补充防退化
-keep class com.lykeke.launcher.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
