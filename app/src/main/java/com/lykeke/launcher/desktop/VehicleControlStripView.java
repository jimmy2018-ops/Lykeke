package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

/**
 *
 * <p>固定放在壁纸模式大卡行下方、小磁贴行上方，一次把空调 / 座椅记忆 / 驾驶模式 /
 * 胎压 / 蓝牙音频 / 360 全景铺成等权一排，全部按 {@code GlassArea.MAIN} 液态玻璃走并接入
 * {@link CardRegistration} 与旋钮方向键焦点流。
 */
public class VehicleControlStripView extends LinearLayout {

    /** 六项车控操作回调。 */
    public interface Listener {
        void onClimateRequested();
        void onSeatMemoryRequested();
        void onDriveModeRequested();
        void onTireSettingsRequested();
        void onBluetoothAudioRequested();
        void onCamera360Requested();
    }

    private final VehicleControlCapsuleView[] capsules;
    private Listener listener;

    public VehicleControlStripView(Context context) {
        this(context, null);
    }

    public VehicleControlStripView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setClipChildren(false);
        setClipToPadding(false);

        Resources res = context.getResources();
        setContentDescription(res.getString(R.string.vehicle_control_row_desc));
        int gap = res.getDimensionPixelSize(R.dimen.card_spacing);
        VehicleControlGlyphs glyphs = new VehicleControlGlyphs();

        VehicleControlGlyphs.Kind[] kinds = {
                VehicleControlGlyphs.Kind.CLIMATE,
                VehicleControlGlyphs.Kind.SEAT_MEMORY,
                VehicleControlGlyphs.Kind.DRIVE_MODE,
                VehicleControlGlyphs.Kind.TIRE,
                VehicleControlGlyphs.Kind.BLUETOOTH,
                VehicleControlGlyphs.Kind.CAMERA_360
        };
        int[] labels = {
                R.string.vehicle_control_climate,
                R.string.vehicle_control_seat,
                R.string.vehicle_control_drive,
                R.string.vehicle_control_tire,
                R.string.vehicle_control_bt,
                R.string.vehicle_control_360
        };
        capsules = new VehicleControlCapsuleView[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            final int index = i;
            VehicleControlCapsuleView item = new VehicleControlCapsuleView(
                    context, kinds[i], labels[i], glyphs);
            LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) {
                lp.leftMargin = gap;
            }
            item.setOnClickListener(v -> dispatchAction(index));
            capsules[i] = item;
            addView(item, lp);
        }
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    void registerWith(CardRegistration cards) {
        if (cards == null) {
            return;
        }
        for (VehicleControlCapsuleView item : capsules) {
            cards.register(item);
        }
    }

    void setDayNightMode(int dayNightMode) {
        for (VehicleControlCapsuleView item : capsules) {
            item.setDayNightMode(dayNightMode);
        }
    }

    void setSoftGlassLook(int mode) {
        for (VehicleControlCapsuleView item : capsules) {
            item.setSoftGlassLook(mode);
        }
    }

    int capsuleCount() {
        return capsules.length;
    }

    VehicleControlCapsuleView capsuleAt(int index) {
        return capsules[index];
    }

    private void dispatchAction(int index) {
        if (listener == null) {
            return;
        }
        switch (index) {
            case 0:
                listener.onClimateRequested();
                break;
            case 1:
                listener.onSeatMemoryRequested();
                break;
            case 2:
                listener.onDriveModeRequested();
                break;
            case 3:
                listener.onTireSettingsRequested();
                break;
            case 4:
                listener.onBluetoothAudioRequested();
                break;
            case 5:
                listener.onCamera360Requested();
                break;
            default:
                break;
        }
    }
}
