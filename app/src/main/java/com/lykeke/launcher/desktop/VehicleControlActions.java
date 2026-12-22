package com.lykeke.launcher.desktop;

import android.content.Context;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.climate.HvacPanelManager;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.music.BluetoothMusicSource;

/**
 */
final class VehicleControlActions {

    private VehicleControlActions() {
    }

    static VehicleControlStripView.Listener create(
            final Context context,
            final CommonSettingsHost commonSettings) {
        return new VehicleControlStripView.Listener() {
            @Override
            public void onClimateRequested() {
                if (OverlayPermission.canDrawOverlays(context)) {
                    HvacPanelManager.toggle(context);
                } else {
                    commonSettings.openClimate();
                }
            }

            @Override
            public void onSeatMemoryRequested() {
                commonSettings.openSeatMemory();
            }

            @Override
            public void onDriveModeRequested() {
                commonSettings.openDriveMode();
            }

            @Override
            public void onTireSettingsRequested() {
                commonSettings.openTireSettings();
            }

            @Override
            public void onBluetoothAudioRequested() {
                if (!BluetoothMusicSource.launch(context)) {
                    Toast.makeText(context, R.string.vehicle_control_bt_unavailable,
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onCamera360Requested() {
                if (!Camera360Controller.getInstance(context).launchAvmCamera(context)) {
                    Toast.makeText(context, R.string.vehicle_control_avm_unavailable,
                            Toast.LENGTH_SHORT).show();
                }
            }
        };
    }
}
