# 820A 仪表投屏（DimInteraction）与导航 binder（INaviServer）接口调研

> 版本：v1.0
> 类型：只读调研（不改代码）
> 证据来源：`mirror753.apk`（B 类闭源原型，未加固，可读方法体）+ `1093.apk` 内嵌 `desktop.apk`
> 对应能力位：`FEATURE_DASHBOARD_CAST = 101` / `FEATURE_NAVI_BINDER = 102`

---

## 0. 结论速览

| 项 | 仪表投屏 DimInteraction | 导航 binder INaviServer |
|---|---|---|
| 能否拿到接口定义 | **不能**（系统层类，APK 内无定义，只能从调用处推断） | **能**（`ecarx.naviservice.INaviServer` 完整 AIDL 在 APK 内，含 Stub/Proxy/事务号） |
| 获取方式 | `DimInteraction.create(context)` 静态工厂 | **`bindService`**（不是 `ServiceManager.getService`） |
| 保护机制 | 权限 `android.cevt.dimsupportservice.permission.DIM_MESSAGING` | 服务 `android:permission="ecarx.oem.permission.OPENAPI_NAVI_PERMISSION"`（`privileged\|signature`） |
| 只读 / 有写 | **双向**：推数据到仪表（写），也接收仪表回传操作（读） | **双向**：查询（读）+ 发起/停止导航、静音（写） |
| 无签名能否用 | 大概率不可用（需 DIM_MESSAGING 特权权限），必须降级 | binder 不可用，**但 `ecarx.navi.*` 广播可用**（见 §2.7） |
| 建议 | 反射 + 探测 + 失败静默降级，不做主功能 | 广播优先，binder 作为探测到的加分路径 |

**两条最容易踩的坑**（我们现有代码两条都踩了）：

1. `PlatformProbeImpl` 用 `ServiceManager.getService("ecarx.naviservice")` 探测导航 binder —— **错误**。`ecarx.naviservice` 是**包名**，不是系统服务名；系统服务表里没有这个条目，永远返回 null。
2. `PlatformProbeImpl.CLS_XUI_ADAPTAPI = "com.ecarx.xui.adaptapi.Device"` —— **类名错误**。真实类名是 `com.ecarx.xui.adaptapi.device.Device`（多一层 `device` 包）。且 `getVehicleType()` 是**实例方法**，必须先 `Device.create(context)`，不能 `invoke(null)` 静态调。

两条导致 `FEATURE_DASHBOARD_CAST` / `FEATURE_NAVI_BINDER` 在真机上**恒为 false**，功能永远灰着。

---

## 1. 仪表投屏：`com.ecarx.xui.adaptapi.diminteraction`

### 1.1 包的构成（从两处调用点交叉验证）

| 类 | 证据来源 | 说明 |
|---|---|---|
| `DimInteraction` | mirror753 `NaviDashboardManager`、1093 `DimNaviPresentationController` | 入口工厂类（普通 Java 类，非 AIDL） |
| `DimInteraction.IInteractionCallback` | mirror753（实现方） | 仪表设置回调接口 |
| `INaviInteraction` | mirror753 | 导航投屏接口 |
| `INaviInteraction.INavigationInfo` | mirror753（实现方） | 整包导航信息载体 |
| `INaviInteraction.INavigationInteractionCallback` | mirror753（实现方） | 仪表回传操作回调 |
| `INaviInteraction.IAddress` | mirror753（实现方） | 地址/兴趣点载体 |
| `INaviInteraction.ILaneInfo` | mirror753（实现方） | 车道信息载体 |
| `INaviInteraction.IHighwayExitInfo` | mirror753（实现方） | 高速出口载体 |
| `INaviInteraction.IServiceArea` | mirror753（实现方） | 服务区载体 |
| `INaviInteraction.IRoadCamera` | mirror753（实现方） | 摄像头/限速载体 |
| `com.ecarx.xui.adaptapi.binder.IConnectable` | 1093 | 可选连接管理接口（`connect()` / `registerConnectWatcher()` 已观察；DimInteraction 只观察到 `connect()`） |

> 这些类**都不在 APK 内**（jadx 只有 import 无定义），由车机系统层提供。我方要用只能：反射调用，或自己写同名 `compileOnly` stub（不入库）。

### 1.2 `DimInteraction` 的方法（全部被调用点）

```java
// 工厂入口（静态）
static DimInteraction create(Context context);

// 连接管理（来自 IConnectable，1093 用 instanceof 判过）
void connect();          // 1093: if (dim instanceof IConnectable) dim.connect();  mirror753 未调
// 注：IConnectable 上还观察到 registerConnectWatcher(IConnectWatcher)（1093 对 Car/Device/TPMS 用），
//     DimInteraction 是否继承该方法、是否有 disconnect() —— 未观察到调用点，无法判定

// 导航投屏子接口
INaviInteraction getNaviInteraction();

// 仪表"显示地图"设置项
int  getShowPresentationOption();
void setPresentationToDimSwitch(int type, String packageName, String className, boolean on);

// 仪表设置变化回调
void registerInteractionCallback(DimInteraction.IInteractionCallback cb);
void unregisterInteractionCallback(DimInteraction.IInteractionCallback cb);
```

**`setPresentationToDimSwitch` 参数实测**：

| 调用点 | 实参 | 说明 |
|---|---|---|
| mirror753 `setPresentationToDim(boolean on)` | `(1, "com.autonavi.amapauto", "com.autonavi.amapauto", on)` | 第 3 参误传包名（原型自身的瑕疵） |
| 1093 `setPresentationSwitch` | `(1, "com.autonavi.amapauto", "com.autonavi.amapauto.MainMapActivity", on)` | 第 3 参是 **Activity 全类名** |

→ **正确用法是第 3 参传目标导航 App 的 Activity 全类名**。`type` 恒为 `1`（含义未在 APK 内定义，无法判定）。

**`getShowPresentationOption()` 返回值语义**：`NaviService.handleDIMShowMapSettingChanged(int setting)` 里 `if (2 == setting)` 打日志 "DIMShowMapSetting change to always" → **`2` = 始终显示地图**。其余取值无定义，**无法判定**。

### 1.3 `DimInteraction.IInteractionCallback`

```java
interface IInteractionCallback {
    void onShowPresentationOptionChanged(int showMapOption);   // 仪表侧改了"显示地图"设置时回调
}
```
mirror753 只实现这一个方法 → 接口只有 1 个方法（未观察到其它）。

### 1.4 `INaviInteraction` 的方法（全部被调用点，共 19 个）

**A. 回调注册（2 个）**
```java
void registerNavigationInteractionCallback(INaviInteraction.INavigationInteractionCallback cb);
void unregisterNavigationInteractionCallback(INaviInteraction.INavigationInteractionCallback cb);
```

**B. 整体导航信息（1 个）**
```java
void updateNavigationInfo(INaviInteraction.INavigationInfo info);   // 一次推整包
```

**C. 分项更新（11 个）**
```java
void updateLaneInfo(INaviInteraction.ILaneInfo[] lanes);           // null = 清空车道
void updateHighwayExitInfo(INaviInteraction.IHighwayExitInfo exit); // null = 清空
void updateServiceAreaInfo(INaviInteraction.IServiceArea area);
void updateRoadCameraInfo(INaviInteraction.IRoadCamera camera);
void updateMuteState(int muteState);                               // 0=取消静音 1=静音
void updateTurnByTurnArrow(int arrowId);                           // 转向箭头资源 id
void updateTurnByTurnArrow(String svg);                            // 转向箭头 SVG 字符串
void updateDriveDirection(int direction);                          // 0东 1南 2西 3北 4东北 5东南 6西北 7西南
void updateDistanceToNextGuidancePoint(int distance);
void updateDistanceToDestination(int distance);
void updateETA(int seconds);
void updateNextGuidancePointName(String roadName);
```
（实际 12 项：`updateTurnByTurnArrow` 两个重载）

**D. 地址列表（1 个）**
```java
void updateAddresses(int type, List<INaviInteraction.IAddress> addresses);
```
`type` 实测映射：

| type | 语义 | 证据 |
|---|---|---|
| 0 | 搜索结果 | `onSearchAddress` → `updateAddresses(0, ...)` |
| 1 | 收藏（家/公司/其他） | `updateFavoritePois` / `ACTION_GET_FAVORITE` → `updateAddresses(1, ...)` |
| 2 | 历史目的地 | `setHistoryDestination` → `updateAddresses(2, ...)` |
| 3 | 当前导航目的地 | `updateDestAddress` → `updateAddresses(3, ...)`；`stopNavi` 用 `updateAddresses(3, 空 List)` 清空 |

**E. 导航生命周期（3 个）**
```java
void notifyTurnByTurnStarted();                       // 开始逐向导航
void notifyTurnByTurnStopped();                       // 结束逐向导航
void notifyDestinationReached(String poiName, int param2);  // 到达目的地；mirror753 传 ("", 115)
```
`notifyDestinationReached` 第 2 参 `115` 的语义**无法判定**（无常量定义、无注释）。旁边 `MapStatusCache.DASHBOARD_FIRST_DRAW = 116` 是另一套状态码，不是同一个东西。

### 1.5 回调 `INaviInteraction.INavigationInteractionCallback`（2 个方法）

```java
interface INavigationInteractionCallback {
    void onDoInteractionAction(int action, INaviInteraction.IAddress address);
    void onSearchAddress(String keyword);
}
```

**`onDoInteractionAction` 的 action 码（mirror753 完整 switch，1~6）**：

| action | 语义 | mirror753 处理 |
|---|---|---|
| 1 | 开始导航 | `getMapForOpenAPI().getProxy().startNavi(name, lng, lat)` |
| 2 | 停止导航 | `getMapForOpenAPI(3403).getProxy().stopNavi()` |
| 3 | 静音 | `NaviAudioManager.switchNaviMute(1)` |
| 4 | 取消静音 | `NaviAudioManager.switchNaviMute(0)` |
| 5 | 拉收藏列表 | `UserGetFavoritePois(3)` → `updateAddresses(1, ...)` |
| 6 | 拉历史目的地 | `mapBaseProxy.getHistoryDestination()` |

→ **这就是"仪表投屏是否有写操作"的答案：有。** 用户在仪表盘上点"开始导航/停止导航/静音"，会通过这个回调反向驱动车机导航。我方如果不实现（或实现成空方法），仪表盘上的这些按钮点了没反应 —— 这是可接受的降级，但必须知道。

### 1.6 数据载体接口字段（全部来自 mirror753 的实现类）

```java
interface INaviInteraction.INavigationInfo {
    int     getNavigationStatus();            // 1=导航中 0=未导航（mirror753: isInNavigation ? 1 : 0）
    int     getNavigationTurnId();
    String  getNavigationTurnSVG();           // 转向箭头 SVG 字符串
    String  getNextGuidancePointName();       // 下一引导点路名
    long    getDistanceToNextGuidancePoint(); // 到下一引导点距离
    long    getDistanceToDestination();       // 到终点剩余距离
    long    getETA();                         // 剩余时间
    int     getDrivingDirection();            // 行驶方向 0~7
    int     getMuteState();                   // 0/1
    INaviInteraction.ILaneInfo[]        getLaneInfo();
    INaviInteraction.IHighwayExitInfo   getHighwayExitInfo();
    INaviInteraction.IServiceArea       getServiceAreaInfo();
    INaviInteraction.IRoadCamera        getRoadCameraInfo();
}

interface INaviInteraction.ILaneInfo {
    int    getLaneNumber();       // 车道序号
    int    getLaneBackIconId();   // 车道图标资源 id
    Bitmap getLaneBackIcon();     // 车道图标位图（可空，原型传 null 只用 id）
}

interface INaviInteraction.IAddress {
    String getAddressName();   // 名称
    double getLongitude();
    double getLatitude();
    long   getDistance();      // 距离（米）
    String getCityName();
    String getFullAddress();   // 完整地址
}

interface INaviInteraction.IHighwayExitInfo {
    String getExitNumber();     // 出口编号
    String getExitDirection();  // 出口方向
    int    getEtaDistance();
    int    getEtaTime();
}

interface INaviInteraction.IServiceArea {
    int    getAreaType();
    String getAreaName();
    int    getAreaDistance();
    int    getEtaTime();
}

interface INaviInteraction.IRoadCamera {
    int getCameraType();    // 摄像头类型
    int getAreaDistance();  // 距离
    int getLimitSpeed();    // 限速值
}
```

**关键澄清**：任务里提到的 `RouteInfo` / `PoiInfo` **不属于 Dim 接口**。它们是 `com.ecarx.sdk.navi.model.service.RouteInfo` / `com.ecarx.sdk.navi.model.base.PoiInfo`，是 mirror753 自己的导航模型（同样不在 APK 内，系统层提供）。Dim 侧只认上面的 `IAddress` 等接口，`PoiInfo` 只是 mirror753 内部中转，**我方复刻时完全不需要 `PoiInfo`**。

### 1.7 有没有"投屏开关/开始/停止"

**有，但是两层，别混：**

| 层 | 方法 | 作用 |
|---|---|---|
| 地图画面投屏（V2DIM） | `DimInteraction.setPresentationToDimSwitch(1, pkg, activityCls, on)` | 把**导航 App 的地图画面**整体投到仪表屏 |
| 逐向导航信息投屏（TBT） | `notifyTurnByTurnStarted()` / `notifyTurnByTurnStopped()` + 各 `updateXxx()` | 把**转向/车道/限速/摄像头**等结构化信息推到仪表 |

mirror753 的 `notifyV2DIMState()` 只在 `proxy.isSupportPresentationToDim()` 为 true 时才开（只有高德 `AmapProxy` 返回 true，百度/腾讯返回 false）。

### 1.8 只读还是有写

**双向。**
- 写（我方 → 仪表）：`updateNavigationInfo` / `updateLaneInfo` / `updateAddresses` / `setPresentationToDimSwitch` 等 15 个 `updateXxx` + 3 个 `notifyXxx`
- 读（仪表 → 我方）：`onDoInteractionAction`（开始/停止导航、静音、拉收藏/历史）、`onSearchAddress`（仪表发起搜索）、`onShowPresentationOptionChanged`（仪表改设置）

### 1.9 异常处理（mirror753 的完整兜底矩阵，可直接照抄这套思路）

| 位置 | 兜底 |
|---|---|
| `DimInteraction.create(context)` | `catch (Throwable)` → `dimInteraction` 保持 null |
| `create` 返回 null | `if (dimInteraction != null) { mIsSupportDim = true; initDimNavi(); }` → **null 时 `mIsSupportDim` 保持 false，后续所有 `updateXxx` 因 `mNavigationInteraction == null` 直接跳过** |
| `new NavigationInteractionCallback()` | `catch (NoClassDefFoundError)` + `catch (Throwable)` |
| `getNaviInteraction()` 及其后注册 | `catch (Throwable)` → **`mIsSupportDim = false`**（降级为不支持） |
| 各 `updateXxx` | `catch (NoClassDefFoundError)` / `catch (NoSuchMethodError)` / `catch (Throwable)` 三连，**全部只记日志不抛** |
| `unregisterNavigationInteractionCallback` | 单独 `catch (NoSuchMethodError)`（老固件没这方法） |
| 方法存在性差异 | 大量 `catch (NoSuchMethodError)` 说明**不同固件版本的 DimInteraction 方法集不一致**，必须按方法粒度兜底，不能只在入口兜 |

→ 我方实现要点：**每个 SDK 调用单独 try-catch，不能包一层大 try**。原型用 `NoSuchMethodError` 兜底说明真实车机上确实存在方法缺失。

---

## 2. 导航 binder：`ecarx.naviservice.INaviServer`

### 2.1 怎么获取（**不是 ServiceManager**）

全文搜 `ServiceManager` / `addService` 在 mirror753 的 `ecarx.*` 包里**零命中**。真实获取路径是 **`bindService`**：

```java
// mirror753 自己就是这个 Service 的提供方，服务声明在 manifest：
<service android:name="ecarx.naviservice.service.NaviService"
         android:exported="true"
         android:enabled="true"
         android:permission="ecarx.oem.permission.OPENAPI_NAVI_PERMISSION">
    <intent-filter>
        <action android:name="ecarx.intent.action.NAVI_SERVICE_STARTED"/>
        <category android:name="ecarx.intent.category.NAVI"/>
    </intent-filter>
</service>
```

| 项 | 值 |
|---|---|
| 包名 | `ecarx.naviservice` |
| 服务类 | `ecarx.naviservice.service.NaviService` |
| action | `ecarx.intent.action.NAVI_SERVICE_STARTED` |
| category | `ecarx.intent.category.NAVI`（**必需**，`onBind` 里强校验，无此 category 返回 null） |
| 权限 | `ecarx.oem.permission.OPENAPI_NAVI_PERMISSION`，`protectionLevel="privileged\|signature"` |
| Binder 接口 | `ecarx.naviservice.INaviServer`，`DESCRIPTOR = "ecarx.naviservice.INaviServer"` |

`NaviService.onBind` 的校验逻辑：
```java
if (ACTION_NAVI_SERVICE_STARTED.equals(intent.getAction())) {
    for (String category : intent.getCategories()) {
        if (CATEGORY_NAVI.equals(category)) return mNaviServerBinder;
    }
    return null;
}
return null;
```

> **`ServiceManager.getService("ecarx_navi_service_default_vendor")` 的真相**：那串字符串是 `MapManager.ECARX_NAVI_SERVICE_DEFAULT_VENDOR`，用于 **`Settings.Global` 存"默认地图厂商 id"**（0=高德 1=百度 2=腾讯 3=EasyConn），**跟 binder 完全无关**。任务描述里的猜测不成立。

**签名门槛**：`PLATFORM.RSA` / `PLATFORM.SF`（Android 平台签名证书，`CN=Android, O=Android, C=US`），`protectionLevel` 含 `signature` → **非平台签名的 App 调 `bindService` 会抛 `SecurityException`**。

### 2.2 全部 15 个方法（含事务号，AIDL 完整可复刻）

| # | 事务号 | 方法签名 | 用途（从 `NaviService.mNaviServerBinder` 方法体确认） | 读写 |
|---|---|---|---|---|
| 1 | 1 | `boolean registerNaviObserver(INaviObserver o)` | 注册导航事件观察者；注册成功后**立即回调一次 `onNaviNotifyAsync`** 推送当前位置 | 读 |
| 2 | 2 | `boolean unregisterNaviObserver(INaviObserver o)` | 注销观察者，并清理该 pid 的 OpenAPI 回调映射 | 读 |
| 3 | 3 | `boolean muteNaviAudio()` | 导航静音（`switchNaviMute(1)`） | **写** |
| 4 | 4 | `boolean unmuteNaviAudio()` | 取消导航静音（`switchNaviMute(0)`） | **写** |
| 5 | 5 | `boolean goHome()` | 回家导航（`getMapProxy(3400).goHome()`） | **写** |
| 6 | 6 | `boolean goCompany()` | 去公司导航（**实现有 bug：也调 `goHome()`**） | **写** |
| 7 | 7 | `boolean searchNearby(String keyword, double lng, double lat)` | 周边搜索（`getMapProxy(3202).searchNearby(...)`） | **写** |
| 8 | 8 | `boolean stopNavi()` | 停止导航（`getMapProxy(3403).stopNavi()`） | **写** |
| 9 | 9 | `boolean naviTo(String message)` | 用 JSON 消息发起导航；`parseMessage` 解析 `body.message.{messageId,lat,lon,title}` | **写** |
| 10 | 10 | `boolean naviToByNaviInfo(INaviInfo info)` | 用 `INaviInfo` 对象发起导航（比 naviTo 强类型） | **写** |
| 11 | 11 | `String getLocationRoadInfo()` | 取"位置-道路"信息 **JSON 字符串**（见 §2.5） | 读 |
| 12 | 12 | `ILocationService getLocationService()` | 取位置服务 binder（`ecarx.locationservice.ILocationService`） | 读 |
| 13 | 13 | `TransferModel invokeNaviAPI(TransferModel req)` | **同步**调用导航 OpenAPI，直接返回结果 | 读写 |
| 14 | 14 | `int invokeNaviAPIAsync(TransferModel req)` | **异步**调用，结果通过 `onNaviAPICallbackAsync` 回传（按 pid 路由），**恒返回 0** | 读写 |
| 15 | 15 | `void invokeNaviAPIAsyncOneway(TransferModel req)` | **单向**异步，无返回值，内部直接转发到 `invokeNaviAPIAsync` | 读写 |

`ILocationService`（`ecarx.locationservice.ILocationService`，DESCRIPTOR 同名）3 个方法：
```java
ILocation getLastKnownLocation();                                 // TRANSACTION=1
boolean   attachLocationObserver(ILocationObserver o);            // TRANSACTION=2
boolean   detachLocationObserver(ILocationObserver o);            // TRANSACTION=3
```

`INaviInfo`（`ecarx.naviservice.INaviInfo`）5 个方法：
```java
String getMessageID();   // 1
String getSender();      // 2
String getTitle();       // 3
double getLatitude();    // 4
double getLongitude();   // 5
```

### 2.3 `TransferModel` 是什么

`com.ecarx.sdk.navi.model.base.TransferModel<T>` —— **泛型 Parcelable 信封**，**不在 APK 内**（系统层提供）。从 `INaviServer.Stub` 的 `writeToParcel` / `CREATOR.createFromParcel` 用法确认：

```java
public class TransferModel<T> implements Parcelable {
    T getNaviBaseModel();                    // 取内层模型
    void setNaviBaseModel(T model);          // 装内层模型
    // 有 writeToParcel / CREATOR
}
```

**`invokeNaviAPI` 用法**（`NaviService` 完整实现）：

```java
// 同步
TransferModel req = new TransferModel();
req.setNaviBaseModel(naviBaseModel);      // NaviBaseModel 子类，带 protocolID / callbackId
TransferModel rsp = server.invokeNaviAPI(req);
NaviBaseModel result = (NaviBaseModel) rsp.getNaviBaseModel();

// 异步（必须自己设 callbackId，服务端按 callbackId → pid 路由回调）
naviBaseModel.setCallbackId(自增 id);
server.invokeNaviAPIAsync(req);           // 返回 0，结果走 INaviObserver.onNaviAPICallbackAsync
```

`NaviBaseModel` 的关键字段（从 `OpenAPIManager` / `NaviService` 用法确认）：
- `getProtocolID()` / `setProtocolID(int)` —— 协议号，决定走哪个分支
- `getCallbackId()` / `setCallbackId(int)` —— 异步回调关联 id
- `getMapVendor()` / `setMapVendor(int)` —— 目标地图厂商（-1/10 走默认）
- `getPackageName()` / `setPackageName(String)`

`OpenAPIManager.apiRequestSync` 的协议号分支（**这是 invokeNaviAPI 的真实能力边界**）：

| protocolID | 行为 |
|---|---|
| 3410 | `getRouteInfo` → **直接返回 errorCode=-1**（未实现） |
| 3412 | `setPreferMap`（切默认地图，权限校验：只有 `com.ecarx.navitest` 或高德包名能设 0） |
| 2000 | `getLastKnownLocation` → 返回 `RspLocation` |
| 2001 | 原样返回 req（**探活/版本查询**） |
| 3006 | 退出地图 |
| 3202 | 周边搜索 |
| 3400 | 回家/去公司 |
| 3403 | 停止导航 |
| 3003 | 退出地图（带弹窗确认） |
| 3800 | 推送消息事件 |
| 其它 | 转发给地图 SDK 代理 |

→ **`invokeNaviAPI` 不是万能通道**，实际可用的是 2000/2001/3006/3202/3400/3403/3412 这几个；3410 是坏的。

### 2.4 `INaviObserver` 回调（8 个）

| 事务号 | 方法 | 触发时机（从 `NaviService` 实现反推） | 单/双向 |
|---|---|---|---|
| 1 | `guideInfoChange(int, String, String, int×12, double, double, int×10, String, int, boolean)` | 引导信息变化（30 个参数） | 双向 |
| 2 | `naviStateChange(int state)` | 导航状态变化（8/9/10/11/16/17/18/24/25/28/29/33/35/116/209） | 双向 |
| 3 | `onLocationRoadInfo(String json)` | 位置-道路信息变化 | 双向 |
| 4 | `onRoadConditions(String json)` | 路况变化 | 双向 |
| 5 | `onNaviAPICallback(TransferModel)` | 同步 API 回调 | 双向 |
| 6 | `onNaviAPICallbackAsync(TransferModel)` | **异步 API 结果**（`invokeNaviAPIAsync` 的回包，按 pid 路由） | 单向 |
| 7 | `onNaviNotify(TransferModel)` | 导航事件通知 | 双向 |
| 8 | `onNaviNotifyAsync(TransferModel)` | **导航事件通知（单向）**，注册时立即推一次当前位置 | 单向 |

**实测只有 6 和 8 被真正调用**（全文搜 `.onNaviNotify(` / `.onNaviAPICallback(` 只命中 912/981/1010 三处，全是 Async 版本）。1~5、7 在 mirror753 里**声明了但从未调用** → 我方实现成空方法即可。

`naviStateChange` 的状态码（来自 `MapStatusCache.cacheNaviState`）：

| 码 | 语义 |
|---|---|
| 8 | 开始引导 |
| 9 | 停止引导 |
| 10 / 11 / 116 | 模拟导航开始 / 首帧绘制 |
| 16 / 33 | App 启动（加状态 1） |
| 17 / 35 | App 退出 |
| 18 | 进入后台 |
| 24 / 25 | 巡航开始 / 结束 |
| 28 / 29 | 路线规划中 / 结束 |
| 209 | 已到达目的地 |

### 2.5 `getLocationRoadInfo()` 返回的 JSON（8 个字段）

```
ToPoiName / ToPoiAddr / ToPoiLatitude / ToPoiLongitude
FromPoiName / FromPoiAddr / FromPoiLatitude / FromPoiLongitude
```
来自 `SharedPreferences`（文件名 `navi_locationroad`，`LocationRoadEntity` 类），**不是实时定位**，是缓存的"从哪到哪"。

### 2.6 只读还是有写

**双向，且写操作占比更高。** 15 个方法里 8 个是写（mute/unmute/goHome/goCompany/searchNearby/stopNavi/naviTo/naviToByNaviInfo），4 个是读，3 个是通用 API 通道。

**我方风险点**：`naviTo` / `naviToByNaviInfo` / `goHome` / `goCompany` / `searchNearby` 都会**真实驱动车机导航 App**，属于"会影响用户当前导航状态"的写操作。做之前要用户明确同意，且不能自动触发。

### 2.7 异常处理

| 场景 | mirror753 做法 | 我方应做 |
|---|---|---|
| `bindService` 抛 `SecurityException` | 原型不涉及（它自己是服务端） | **必须 catch**，降级到广播路径 |
| `bindService` 返回 false | — | 降级到广播路径 |
| `onServiceConnected` 拿到 null binder | — | 视为失败，降级 |
| `INaviServer.asInterface(binder)` 返回 null | AIDL 内已判 `obj == null → return null` | 判 null 再降级 |
| `RemoteException` | 服务端每个方法都 `throws RemoteException`，客户端必须 catch | 每个调用单独 catch，失败即断开重连 |
| `DeadObjectException` | — | 视同断开，清空引用，延迟重连 |
| 服务端未注册观察者 | `registerNaviObserver` 内部 `RemoteCallbackList` | 注册失败则不依赖回调，改轮询 `getLocationRoadInfo()` |

**可用的替代路径（无签名也能走）：`ecarx.navi.*` 广播**

`BaseWidgetProvider` 在 manifest 里注册了 18 个 action 的 receiver，**`<receiver>` 标签上没有 `android:permission`**：

```
ecarx.navi.GO_HOME              → mapBaseProxy.goHome()
ecarx.navi.GO_COMPANY           → mapBaseProxy.goCompany()
ecarx.navi.START_NAVI           → mapBaseProxy.launchMap()
ecarx.navi.STOP_NAVI            → mapBaseProxy.stopNavi()
ecarx.navi.DESTINATION_SEARCH   → mapBaseProxy.openDestinationSearch()
ecarx.navi.MUTE_CHANGED         → NaviAudioManager.switchNaviMute()（切换）
ecarx.navi.GO_OIL               → 无处理（default 分支直接 return）
ecarx.navi.UPDATE_GUIDEINFO / UPDATE_STATUS / REFRESH_WIDGET / PUSH_MSG_HANDLE /
PUSH_MSG_CANCEL / ARRIVED_DESTINATION_CANCEL / TOGGLE_REMAINTIME_DISPLAY /
SKIP_COMPASS / EXIT_COMPASS     → 发 EventBus 事件或空实现
```

→ **这是 `FEATURE_NAVI_BINDER` 真正该走的路径**：广播能覆盖 goHome/goCompany/stopNavi/静音 4 个核心写操作，binder 只用来补"读导航状态"。

---

## 3. 两块的关系

### 3.1 独立性

**接口上完全独立，实现上由同一套数据驱动。**

| | 仪表投屏 DimInteraction | 导航 binder INaviServer |
|---|---|---|
| 所在包 | `com.ecarx.xui.adaptapi.diminteraction`（系统 XUI 层） | `ecarx.naviservice`（导航服务 App） |
| 获取方式 | 静态工厂 `create(context)` | `bindService` |
| 权限 | `DIM_MESSAGING` | `OPENAPI_NAVI_PERMISSION` |
| 依赖关系 | **不依赖** INaviServer | **不依赖** DimInteraction |

两者互不 import、互不引用。

### 3.2 原型里的配合方式（关键）

mirror753 里的真实链路是**两条并行管道，共用同一个数据源**，**不是**"INaviServer 拿数据 → 投屏到仪表"：

```
                        ┌── 地图 SDK（高德 AutoProtocol / 百度 / 腾讯）
                        │      ↓ MapEvent(1000 引导信息 / 1009 车道 / 1013 出口 ...)
                        │
        ┌───────────────┴────────────────┐
        │                                │
        ▼                                ▼
  ① NaviDashboardManager         ② NaviService.mCallbacks
     （直接吃地图 SDK 数据）          （RemoteCallbackList<INaviObserver>）
        │                                │
        ▼                                ▼
  DimInteraction.getNaviInteraction()   INaviServer 的调用方
        │                                （外部第三方 App）
        ▼
  仪表盘（车机 DIM）
```

**要点：**
1. `NaviDashboardManager` **不通过 INaviServer 拿数据**，它直接订阅地图 SDK 的 `EventBus`（`MapEvent` 1000/1009/1013/1015/1016/1019/1020/1027），再把结果转成 `INaviInteraction` 的载体推给仪表。
2. `INaviServer` 的 `INaviObserver` 回调（`guideInfoChange` 等）在 mirror753 里**根本没实现**（只有 Async 两个被调），说明它是给**外部第三方 App** 用的，不是内部投屏用的。
3. 两条管道唯一的交汇点是 `NaviService`：它同时持有 `naviDashboardManager` 和 `mNaviServerBinder`，`onMapEvent` 里一个 switch 分发给两边。

### 3.3 对我方的含义

- **不需要**先打通 INaviServer 才能做仪表投屏。两块可以**完全独立实现、独立降级**。
- 如果我方自己做导航（用高德广播 10019/12205/10031 拿导航数据），那么"仪表投屏"的数据源就是**我方自己的导航数据**，跟 INaviServer 一点关系都没有。
- `INaviServer` 的价值只是"借用系统导航 App 的能力"（回家/去公司/停止/静音），跟投屏无关。

---

## 4. 我们现有代码的偏差（必须修）

`app/src/main/java/com/lykeke/launcher/data/PlatformProbeImpl.java`：

| 行 | 现有值 | 正确值 | 后果 |
|---|---|---|---|
| 30 | `CLS_XUI_ADAPTAPI = "com.ecarx.xui.adaptapi.Device"` | `"com.ecarx.xui.adaptapi.device.Device"` | `Class.forName` 恒抛 `ClassNotFoundException` → `hasEcarxXuiAdaptapi()` **恒 false** |
| 42 | `SERVICE_NAVI = "ecarx.naviservice"`，走 `ServiceManager.getService` | 不是系统服务，必须 `bindService`（action + category） | `hasNaviBinder()` **恒 false** |
| 209 | `device.getMethod("getVehicleType").invoke(null)` | `Device.create(ctx)` 后 `.getVehicleType()`（**实例方法**） | 即使类名修对，也抛 `NullPointerException`/`IllegalArgumentException` → `vehicleType` 恒 `"unknown"` |
| 91 | `inferPlatform(vehicle, open, androidCar, mcar)` 未用 `navi` | — | 逻辑上无碍，但 `naviBinder` 探测结果被丢弃 |

**连带影响**：`CapabilityGate` 的 `FEATURE_DASHBOARD_CAST` / `FEATURE_NAVI_BINDER` 在真机 820A 上恒为 `false`，两个功能永远灰着。这解释了为什么"820A 剩余 2 块平台独有功能"一直没落地 —— 不是 SDK 不可用，是探测写错了。

---

## 5. 能不能做的结论

### 5.1 仪表投屏（FEATURE_DASHBOARD_CAST）

**能写代码，但真机可用性取决于签名，不能作为主功能。**

| 维度 | 判定 |
|---|---|
| 接口定义完整性 | ✅ 足够（19 个方法 + 7 个载体接口 + 2 个回调接口全部从调用点还原） |
| 编译期可行性 | ⚠️ 类不在 APK 内 → 只能**反射**，或自写 `compileOnly` stub（不入库、不进 APK） |
| 运行期权限 | ❌ 需 `android.cevt.dimsupportservice.permission.DIM_MESSAGING`（系统 dimsupportservice 定义，通常 `signature\|privileged`）。我方无平台签名 → `create()` 很可能返回 null 或抛 `SecurityException` |
| 原型证据 | mirror753 和 1093 都是 `PLATFORM.RSA` 平台签名（1093 还带 `sharedUserId="android.uid.system"`） |
| 建议 | **做成"探测到就开，探测不到就静默降级"**。UI 上不承诺"一定投屏"，只在本机探测到 `DimInteraction.create()` 返回非 null 时才显示入口；否则灰掉并提示"本车机不支持仪表投屏" |

**实现顺序建议**：
1. 先修 `PlatformProbeImpl` 的类名/实例方法/ServiceManager 三个 bug
2. 探测改成"`create()` 真的返回非 null 才算 true"（而不是 `Class.forName`）
3. 用反射封装一个 `DimCastClient`，每个方法独立 try-catch（照 §1.9 的兜底矩阵）
4. 只做**只读投屏**（`updateNavigationInfo` + `updateLaneInfo` + `updateAddresses`），**先不实现 `onDoInteractionAction`**（避免用户在仪表上点了开始导航却没人响应 → 体验更差）
5. 回调注册 `INavigationInteractionCallback` 时全部空实现 + 日志

### 5.2 导航 binder（FEATURE_NAVI_BINDER）

**binder 路径基本不可用，但广播路径可用，应改判定口径。**

| 路径 | 可用性 | 说明 |
|---|---|---|
| `bindService` + `INaviServer` | ❌ 无签名不可用 | 服务 `protectionLevel="privileged\|signature"` |
| `ecarx.navi.*` 广播 | ✅ 大概率可用 | receiver 无 `android:permission`，可覆盖 goHome/goCompany/stopNavi/静音 |
| `ecarx.naviservice.startnavi` 广播 | ⚠️ 可用但危险 | 直接 `startActivity` 拉起高德 `UsbFillActivity` |

**建议**：
- `hasNaviBinder()` 的语义改为 **"能调起车机导航"**，探测方式 = `PackageManager` 查 `ecarx.naviservice` 是否安装（而不是 `ServiceManager`）
- 实际实现走**广播**，不用 binder
- `INaviServer` 的 AIDL 复刻（15 个方法 + 事务号已在 §2.2 给全）**先不做**，留作"如果用户机器有签名再说"

### 5.3 两块关系结论

**完全独立，可分两批做，互不阻塞。** 且两块都**不应依赖对方**：
- 仪表投屏的数据源 = 我方自己的导航数据（高德广播）
- 导航 binder = 借用系统导航 App 的 4 个动作（广播即可）

---

## 6. 无法判定项（不编造）

| 项 | 原因 |
|---|---|
| `setPresentationToDimSwitch` 第 1 参 `type=1` 的枚举含义 | 无常量定义，两处调用都硬编码 1 |
| `getShowPresentationOption()` 除 `2`（always）外的取值 | 只观察到 `2` 有语义注释 |
| `notifyDestinationReached(String, int)` 第 2 参 `115` 的含义 | 无常量、无注释 |
| `INaviInteraction.IAddress` 是否有更多方法 | 只观察到 mirror753 实现的 6 个 |
| `DimInteraction` 是否有更多方法（如断开/重连） | 只观察到 7 个被调用 |
| `INaviInteraction.INavigationInfo` 是否还有 setter/更多 getter | 只观察到 13 个 |
| `DimInteraction.create()` 在无签名车机上的确切行为（返回 null / 抛异常 / 返回可用对象但方法失败） | **必须在真机验证**，APK 内无实现 |
| `android.cevt.dimsupportservice.DimSupportManager`（1093 用的另一条路径） | 1093 用反射创建，`getNavigationManager()` / `updateNavigationAppState(boolean)`；类不在 APK 内，**与 DimInteraction 是两套并行入口**，本报告未展开 |

---

## 7. 来源与合规

- 本调研为 **B 类闭源软件行为观察**（已存档的接口实读记录已登记）
- 只记录 **API 形态（类名 / 方法签名 / 常量值 / 调用关系）**，**未复制任何代码实现、字符串资源、图片资源**
- 文中 `PLATFORM.RSA` 仅记录"存在平台签名"这一事实，**未提取、未保存、未提交任何证书内容**
- 厂商 SDK（`com.ecarx.xui.adaptapi` / `com.ecarx.sdk.navi.model`）属 C 类，**不入库**；如需 stub 只放本地 `compileOnly` 且 `.gitignore` 排除
