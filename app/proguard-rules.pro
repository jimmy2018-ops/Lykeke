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

# ── QuickJS 桥（third_party/quickjs-shim）──────────────────────────────────────
# libquickjs-android-wrapper.so 按字符串在 dex 里查类与方法，R8 看不见这类引用。
# 实测 native（x86 .so）里写死的名字：
#   com/whl/quickjs/wrapper/{JSObject,JSArray,JSFunction,JSCallFunction,
#                            QuickJSContext,ModuleLoader,JSObjectCreator}
#   callFunctionBack (I[Ljava/lang/Object;)Ljava/lang/Object;
#   getPointer ()J        removeCallFunction (I)V
#   getCreator ()Lcom/whl/quickjs/wrapper/JSObjectCreator;
#   newObject / newArray / newFunction(...)
# 不 keep 的后果：release 包一进 JS 引擎就 ClassNotFound / NoSuchMethodError，
# 而 debug 包（minifyEnabled false）永远看不到——上一轮 11/11 全过正是栽在这里。
-keep class com.whl.quickjs.wrapper.** { *; }
-keep class com.whl.quickjs.android.** { *; }

# ── JS 音源引擎（music/source/js）────────────────────────────────────────────
# 这层被反射/回调穿过：JsScriptRuntime 的方法名被 JsSourceProtocol 与
# lx 桥按字符串回调，JsLxBridge 的字段经 JSON 序列化。
# 入口 ThirdPartyMusicSource.resolveStream 从被 shrink 掉的路径进来时，
# 整包会被判死（实测 release 包里 JsScriptRuntime/JsGlobals/JsLxBridge/
# JsSourceProtocol 全部消失）；显式保留整包，让引擎不依赖调用方是否侥幸可达。
-keep class com.lykeke.launcher.music.source.js.** { *; }
-keep class com.lykeke.launcher.music.source.ThirdPartyMusicSource { *; }
-keep class com.lykeke.launcher.ThirdPartyPlayRunner { *; }

# MainActivity：AAPT 为 manifest 组件生成的 `-keep class X { <init>(); }`
# 把保留面收窄成只剩构造器，于是 bindMusicSearch / openMusicSearchPage
# 这类「只被本类监听器调用」的私有方法被剪除，音乐搜索页随之整页消失。
# 显式把两个入口方法钉回去（其余成员仍交给 R8 正常收缩）。
-keepclassmembers class com.lykeke.launcher.MainActivity {
    void openMusicSearchPage();
    void bindMusicSearch(com.lykeke.launcher.music.MusicSearchPage);
    void unbindMusicSearch();
}
