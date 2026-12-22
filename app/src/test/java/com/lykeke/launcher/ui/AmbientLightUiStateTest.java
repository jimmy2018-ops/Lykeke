package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientDomainStatus;
import com.lykeke.launcher.domain.ambient.AmbientFeature;
import com.lykeke.launcher.domain.ambient.AmbientOperation;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.CommandTicket;
import com.lykeke.launcher.domain.ambient.DomainIntValue;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

/**
 */
public class AmbientLightUiStateTest {

    @Test
    public void pendingStateDisablesControlAndHasEmptyZones() {
        AmbientLightUiState state = new AmbientLightUiState();
        state.applyResult(AmbientPageResult.ready(
                1L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));

        assertTrue(state.isPendingChannel());
        assertFalse(state.isSelectedControlEnabled());
        assertTrue(state.sortedZones().isEmpty());
        assertNull(state.selectedZoneOrNull());
        assertEquals(R.string.ambient_channel_pending, state.channelBadgeTextRes());
        assertEquals(AmbientLightUiState.StatusTone.OFFLINE, state.channelTone());
        assertEquals(R.string.ambient_state_unavailable, state.masterBadgeTextRes());
        assertEquals(R.string.ambient_state_unverified, state.musicSyncBadgeTextRes());
    }

    @Test
    public void preferencesDistinguishNullVsFalseAndNeverMasqueradeAsObserved() {
        AmbientLightUiState state = new AmbientLightUiState();
        AmbientStateSnapshot.UserPreferences unsetPrefs = new AmbientStateSnapshot.UserPreferences(
                null, null, null, null, DomainIntValue.unknown());
        state.applyResult(AmbientPageResult.ready(1L, AmbientCapabilities.EMPTY,
                new AmbientStateSnapshot(unsetPrefs, AmbientStateSnapshot.VehicleObserved.EMPTY,
                        null, null)));

        assertEquals(R.string.ambient_pref_master_unset, state.prefMasterTextRes());
        assertFalse(state.hasObservedMaster());
        assertFalse(state.hasObservedColor());

        AmbientStateSnapshot.UserPreferences falsePrefs = new AmbientStateSnapshot.UserPreferences(
                Boolean.FALSE, null, null, null, DomainIntValue.unknown());
        state.applyResult(AmbientPageResult.ready(1L, AmbientCapabilities.EMPTY,
                new AmbientStateSnapshot(falsePrefs, AmbientStateSnapshot.VehicleObserved.EMPTY,
                        null, null)));

        assertEquals(R.string.ambient_pref_master_off, state.prefMasterTextRes());
        assertFalse("偏好绝不能冒充车端观测", state.hasObservedMaster());

        AmbientStateSnapshot.UserPreferences truePrefs = new AmbientStateSnapshot.UserPreferences(
                Boolean.TRUE, null, null, null, DomainIntValue.unknown());
        state.applyResult(AmbientPageResult.ready(1L, AmbientCapabilities.EMPTY,
                new AmbientStateSnapshot(truePrefs, AmbientStateSnapshot.VehicleObserved.EMPTY,
                        null, null)));

        assertEquals(R.string.ambient_pref_master_on, state.prefMasterTextRes());
    }

    @Test
    public void zonesAreSortedLexicographicallyByRawKey() {
        AmbientCapabilities caps = AmbientCapabilities.builder()
                .addZone(AmbientZoneId.of("z_b"))
                .addZone(AmbientZoneId.of("z_a"))
                .setAvailability(AmbientFeature.MASTER_POWER, AmbientOperation.READ,
                        AmbientCapabilities.Availability.AVAILABLE)
                .build();
        AmbientLightUiState state = new AmbientLightUiState();
        state.applyResult(AmbientPageResult.ready(1L, caps, AmbientStateSnapshot.empty()));

        assertFalse(state.isPendingChannel());
        List<AmbientZoneId> zones = state.sortedZones();
        assertEquals(2, zones.size());
        assertEquals("z_a", zones.get(0).key);
        assertEquals("z_b", zones.get(1).key);

        state.selectZone(zones.get(1));
        assertEquals("z_b", state.selectedZoneOrNull().key);
        assertEquals(R.string.ambient_ctrl_zone_unavailable, state.detailActionTextRes());
    }

    @Test
    public void refreshLifecycleAndOutcomeTextsAreAccurate() {
        AmbientLightUiState state = new AmbientLightUiState();
        assertFalse("READY 前不能触发刷新", state.canTriggerRefresh());

        state.applyResult(AmbientPageResult.ready(
                1L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));
        assertTrue(state.canTriggerRefresh());

        state.markRefreshing();
        assertFalse("刷新在途禁止重入", state.canTriggerRefresh());
        assertEquals(R.string.ambient_action_refreshing, state.bottomStatusTextRes());

        state.applyResult(AmbientPageResult.refreshed(1L, AmbientCapabilities.EMPTY,
                AmbientStateSnapshot.empty(), CommandOutcome.NOT_IMPLEMENTED));
        assertTrue(state.canTriggerRefresh());
        assertEquals(R.string.ambient_outcome_not_implemented, state.bottomStatusTextRes());
        assertEquals(AmbientLightUiState.StatusTone.OFFLINE, state.bottomTone());

        state.applyResult(AmbientPageResult.refreshed(1L, AmbientCapabilities.EMPTY,
                AmbientStateSnapshot.empty(), CommandOutcome.ACCEPTED));
        assertEquals(R.string.ambient_outcome_accepted, state.bottomStatusTextRes());
        assertEquals(AmbientLightUiState.StatusTone.OK, state.bottomTone());
    }

    @Test
    public void adapterAcceptedWithPrefsSaveFailedShowsExplicitMessage() {
        AmbientStateSnapshot.CommandEnd end = new AmbientStateSnapshot.CommandEnd(
                new CommandTicket(1L, 1L), AmbientFeature.MASTER_POWER,
                CommandOutcome.FAILED, null, true);
        AmbientStateSnapshot snap = new AmbientStateSnapshot(
                null, AmbientStateSnapshot.VehicleObserved.EMPTY,
                null, Collections.singletonList(end));

        AmbientLightUiState state = new AmbientLightUiState();
        state.applyResult(AmbientPageResult.ready(1L, AmbientCapabilities.EMPTY, snap));

        assertEquals(R.string.ambient_outcome_prefs_save_failed, state.bottomStatusTextRes());
        assertEquals(AmbientLightUiState.StatusTone.DANGER, state.bottomTone());
        assertTrue(state.hasAnomalyFor(AmbientFeature.MASTER_POWER));
    }

    @Test
    public void subCardsStackOnlyBelow360Dp() {
        assertTrue(AmbientLightUiState.shouldStackSubCards(359, 1.0f));
        assertFalse(AmbientLightUiState.shouldStackSubCards(360, 1.0f));
        assertTrue(AmbientLightUiState.shouldStackSubCards(539, 1.5f));
        assertFalse(AmbientLightUiState.shouldStackSubCards(540, 1.5f));
        assertFalse(AmbientLightUiState.shouldStackSubCards(0, 1.0f));
    }

    @Test
    public void verifiedObservedValuesAreReadWithoutFabrication() {
        AmbientStateSnapshot.VehicleObserved obs = new AmbientStateSnapshot.VehicleObserved(
                DomainIntValue.ofVerified(1), DomainIntValue.ofVerified(255));
        AmbientLightUiState state = new AmbientLightUiState();
        state.applyResult(AmbientPageResult.ready(1L, AmbientCapabilities.EMPTY,
                new AmbientStateSnapshot(null, obs, null, null)));

        assertTrue(state.hasObservedMaster());
        assertTrue(state.hasObservedColor());
    }
}
