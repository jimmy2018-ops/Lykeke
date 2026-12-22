package com.lykeke.launcher.ui;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientDomainStatus;
import com.lykeke.launcher.domain.ambient.AmbientFeature;
import com.lykeke.launcher.domain.ambient.AmbientOperation;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.DomainIntValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 *
 * <p>零 {@code android.view.*} 依赖，可在纯 JVM 单测中完整验证：
 * <ul>
 *   <li>Pending / EMPTY 下禁控与零虚构分区；</li>
 *   <li>{@code observed} 与 {@code preferences} 严格分离，绝不互相冒充；</li>
 *   <li>{@code null}（未设置）与显式 {@code false}（已设置关）明确区分；</li>
 *   <li>{@code ACCEPTED} 仅文案「已受理（待读回）」，绝不宣称已生效；</li>
 *   <li>右区 &lt; 360dp 自动垂直堆叠判据。</li>
 * </ul>
 */
final class AmbientLightUiState {

    /** 左侧索引选中项：全局总控。 */
    static final String KEY_MASTER = "master";
    /** 左侧索引选中项：音乐同步。 */
    static final String KEY_MUSIC_SYNC = "music_sync";
    /** 左侧索引选中项前缀：已验证分区。 */
    static final String KEY_ZONE_PREFIX = "zone:";
    /** 右区观测/偏好子卡并排转垂直堆叠的宽度阈值（dp，界面规范.md §18.2）。 */
    static final float SUBCARD_STACK_THRESHOLD_DP = 360f;
    /** 禁用态透明度（界面规范.md §18.2 / §16.1）。 */
    static final float DISABLED_ALPHA = 0.45f;

    /** 状态圆点语义色档位。 */
    enum StatusTone {
        OK,
        WARN,
        DANGER,
        OFFLINE
    }

    private String selectedKey = KEY_MASTER;
    private boolean closed;
    private boolean refreshing;
    private AmbientPageResult.Kind lastKind;
    private CommandOutcome lastOutcome;
    private AmbientCapabilities capabilities = AmbientCapabilities.EMPTY;
    private AmbientStateSnapshot snapshot = AmbientStateSnapshot.empty();

    String selectedKey() {
        return selectedKey;
    }

    void selectMaster() {
        selectedKey = KEY_MASTER;
    }

    void selectMusicSync() {
        selectedKey = KEY_MUSIC_SYNC;
    }

    void selectZone(AmbientZoneId zone) {
        if (zone != null && zone.key != null) {
            selectedKey = KEY_ZONE_PREFIX + zone.key;
        }
    }

    boolean isClosed() {
        return closed;
    }

    void markClosed() {
        closed = true;
        refreshing = false;
    }

    boolean isRefreshing() {
        return refreshing;
    }

    void markRefreshing() {
        if (!closed) {
            refreshing = true;
        }
    }

    boolean canTriggerRefresh() {
        return !closed && !refreshing
                && (lastKind == AmbientPageResult.Kind.READY
                || lastKind == AmbientPageResult.Kind.REFRESHED);
    }

    void applyResult(AmbientPageResult result) {
        if (result == null || closed) {
            return;
        }
        lastKind = result.kind;
        refreshing = false;
        if (result.kind == AmbientPageResult.Kind.READY
                || result.kind == AmbientPageResult.Kind.REFRESHED) {
            capabilities = result.capabilities != null
                    ? result.capabilities : AmbientCapabilities.EMPTY;
            snapshot = result.snapshot != null
                    ? result.snapshot : AmbientStateSnapshot.empty();
            lastOutcome = result.refreshOutcome;
            ensureValidSelection();
        } else {
            lastOutcome = null;
        }
    }

    AmbientCapabilities capabilities() {
        return capabilities;
    }

    AmbientStateSnapshot snapshot() {
        return snapshot;
    }

    /** 返回按 key 字典序排列的已验证分区（不造「区域1/2/3」或物理名称）。 */
    List<AmbientZoneId> sortedZones() {
        Set<AmbientZoneId> raw = capabilities.zones();
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<AmbientZoneId> sorted = new ArrayList<AmbientZoneId>(raw);
        Collections.sort(sorted, new Comparator<AmbientZoneId>() {
            @Override
            public int compare(AmbientZoneId a, AmbientZoneId b) {
                String ka = a == null || a.key == null ? "" : a.key;
                String kb = b == null || b.key == null ? "" : b.key;
                return ka.compareTo(kb);
            }
        });
        return sorted;
    }

    AmbientZoneId selectedZoneOrNull() {
        if (!selectedKey.startsWith(KEY_ZONE_PREFIX)) {
            return null;
        }
        String target = selectedKey.substring(KEY_ZONE_PREFIX.length());
        for (AmbientZoneId zone : sortedZones()) {
            if (target.equals(zone.key)) {
                return zone;
            }
        }
        return null;
    }

    private void ensureValidSelection() {
        if (KEY_MASTER.equals(selectedKey) || KEY_MUSIC_SYNC.equals(selectedKey)) {
            return;
        }
        if (selectedZoneOrNull() == null) {
            selectedKey = KEY_MASTER;
        }
    }

    /** 当前阶段（Pending）恒禁控：接口未提供 write 通道且能力/域未核实。 */
    boolean isSelectedControlEnabled() {
        return false;
    }

    boolean isPendingChannel() {
        if (!sortedZones().isEmpty()) {
            return false;
        }
        for (AmbientFeature feature : AmbientFeature.values()) {
            if (capabilities.availability(feature, AmbientOperation.READ)
                    == AmbientCapabilities.Availability.AVAILABLE
                    || capabilities.availability(feature, AmbientOperation.WRITE)
                    == AmbientCapabilities.Availability.AVAILABLE) {
                return false;
            }
        }
        return true;
    }

    int channelBadgeTextRes() {
        if (lastKind == AmbientPageResult.Kind.BUSY) {
            return R.string.ambient_channel_busy;
        }
        if (lastKind == AmbientPageResult.Kind.FAILED) {
            return R.string.ambient_channel_failed;
        }
        return isPendingChannel()
                ? R.string.ambient_channel_pending : R.string.ambient_channel_ready;
    }

    StatusTone channelTone() {
        if (lastKind == AmbientPageResult.Kind.BUSY) {
            return StatusTone.WARN;
        }
        if (lastKind == AmbientPageResult.Kind.FAILED) {
            return StatusTone.DANGER;
        }
        return isPendingChannel() ? StatusTone.OFFLINE : StatusTone.OK;
    }

    int masterBadgeTextRes() {
        return isFeatureWriteVerified(AmbientFeature.MASTER_POWER, null)
                ? R.string.ambient_state_available : R.string.ambient_state_unavailable;
    }

    int musicSyncBadgeTextRes() {
        if (isFeatureWriteVerified(AmbientFeature.MUSIC_SYNC, null)) {
            return R.string.ambient_state_available;
        }
        AmbientCapabilities.Availability avail =
                capabilities.availability(AmbientFeature.MUSIC_SYNC, AmbientOperation.WRITE);
        return avail == AmbientCapabilities.Availability.UNAVAILABLE
                ? R.string.ambient_state_unavailable : R.string.ambient_state_unverified;
    }

    int detailActionTextRes() {
        if (KEY_MUSIC_SYNC.equals(selectedKey)) {
            return R.string.ambient_ctrl_music_unverified;
        }
        if (selectedKey.startsWith(KEY_ZONE_PREFIX)) {
            return R.string.ambient_ctrl_zone_unavailable;
        }
        return R.string.ambient_ctrl_master_unavailable;
    }

    private boolean isFeatureWriteVerified(AmbientFeature feature, AmbientZoneId zone) {
        return capabilities.availability(feature, AmbientOperation.WRITE)
                == AmbientCapabilities.Availability.AVAILABLE
                && capabilities.domainStatus(feature, zone) == AmbientDomainStatus.VERIFIED;
    }

    boolean hasObservedMaster() {
        DomainIntValue v = snapshot.observed.masterPower;
        return v != null && v.status() == AmbientDomainStatus.VERIFIED;
    }

    boolean hasObservedColor() {
        DomainIntValue v = snapshot.observed.color;
        return v != null && v.status() == AmbientDomainStatus.VERIFIED;
    }

    int prefMasterTextRes() {
        AmbientStateSnapshot.UserPreferences prefs = snapshot.preferences;
        if (prefs == null || prefs.masterOn == null) {
            return R.string.ambient_pref_master_unset;
        }
        return Boolean.TRUE.equals(prefs.masterOn)
                ? R.string.ambient_pref_master_on : R.string.ambient_pref_master_off;
    }

    boolean hasAnomalyFor(AmbientFeature feature) {
        List<AmbientStateSnapshot.CommandEnd> ends = snapshot.recentEnds;
        if (ends == null || ends.isEmpty()) {
            return false;
        }
        for (int i = ends.size() - 1; i >= 0; i--) {
            AmbientStateSnapshot.CommandEnd end = ends.get(i);
            if (end != null && end.feature == feature) {
                return end.outcome != null && end.outcome != CommandOutcome.ACCEPTED;
            }
        }
        return false;
    }

    int bottomStatusTextRes() {
        if (refreshing) {
            return R.string.ambient_action_refreshing;
        }
        if (lastKind == AmbientPageResult.Kind.BUSY) {
            return R.string.ambient_status_busy;
        }
        if (lastKind == AmbientPageResult.Kind.FAILED) {
            return R.string.ambient_status_failed;
        }
        AmbientStateSnapshot.CommandEnd latest = latestEnd();
        if (latest != null && latest.adapterAccepted && latest.outcome == CommandOutcome.FAILED) {
            return R.string.ambient_outcome_prefs_save_failed;
        }
        if (lastKind == AmbientPageResult.Kind.REFRESHED && lastOutcome != null) {
            return outcomeTextRes(lastOutcome);
        }
        return channelBadgeTextRes();
    }

    StatusTone bottomTone() {
        if (refreshing) {
            return StatusTone.WARN;
        }
        if (lastKind == AmbientPageResult.Kind.BUSY) {
            return StatusTone.WARN;
        }
        if (lastKind == AmbientPageResult.Kind.FAILED) {
            return StatusTone.DANGER;
        }
        AmbientStateSnapshot.CommandEnd latest = latestEnd();
        if (latest != null && latest.adapterAccepted && latest.outcome == CommandOutcome.FAILED) {
            return StatusTone.DANGER;
        }
        if (lastKind == AmbientPageResult.Kind.REFRESHED && lastOutcome != null) {
            return outcomeTone(lastOutcome);
        }
        return channelTone();
    }

    private AmbientStateSnapshot.CommandEnd latestEnd() {
        List<AmbientStateSnapshot.CommandEnd> ends = snapshot.recentEnds;
        if (ends == null || ends.isEmpty()) {
            return null;
        }
        return ends.get(ends.size() - 1);
    }

    private static int outcomeTextRes(CommandOutcome outcome) {
        switch (outcome) {
            case ACCEPTED:
                return R.string.ambient_outcome_accepted;
            case NO_PERMISSION:
                return R.string.ambient_outcome_no_permission;
            case DOMAIN_UNKNOWN:
                return R.string.ambient_outcome_domain_unknown;
            case NO_INTERFACE_EVIDENCE:
                return R.string.ambient_outcome_no_evidence;
            case DISCONNECTED:
                return R.string.ambient_outcome_disconnected;
            case TIMEOUT:
                return R.string.ambient_outcome_timeout;
            case FAILED:
                return R.string.ambient_outcome_failed;
            case NOT_IMPLEMENTED:
            default:
                return R.string.ambient_outcome_not_implemented;
        }
    }

    private static StatusTone outcomeTone(CommandOutcome outcome) {
        switch (outcome) {
            case ACCEPTED:
                return StatusTone.OK;
            case DOMAIN_UNKNOWN:
            case TIMEOUT:
                return StatusTone.WARN;
            case NO_PERMISSION:
            case FAILED:
                return StatusTone.DANGER;
            case NOT_IMPLEMENTED:
            case NO_INTERFACE_EVIDENCE:
            case DISCONNECTED:
            default:
                return StatusTone.OFFLINE;
        }
    }

    /** 右区宽度不足 360dp 时子卡垂直堆叠（界面规范.md §18.2）。 */
    static boolean shouldStackSubCards(int widthPx, float density) {
        if (widthPx <= 0 || density <= 0f) {
            return false;
        }
        return (widthPx / density) < SUBCARD_STACK_THRESHOLD_DP;
    }
}
