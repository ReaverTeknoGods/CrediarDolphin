package com.teknogods.input;

import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.Arrays;

/** Connects Android input devices to TPUI bindings. No emulator-specific page or callback dependencies. */
public final class AndroidGamepads implements InputManager.InputDeviceListener {
    public final boolean touchEnabled, customBindings;
    private final InputManager manager;
    private final GamepadBindings bindings;
    private final int[] devices=new int[GamepadBindings.SLOTS];
    private boolean listening;
    private Runnable onDeviceRemoved;

    /** Event-driven players can republish a released cabinet page without waiting for another input. */
    public synchronized void setOnDeviceRemoved(Runnable listener) { onDeviceRemoved=listener; }

    public AndroidGamepads(Context context, Intent intent) {
        manager=(InputManager)context.getSystemService(Context.INPUT_SERVICE);
        String[] saved=intent.getStringArrayExtra("gamepadBindings");
        customBindings=saved!=null && saved.length!=0;
        touchEnabled=intent.getBooleanExtra("touchControls",true);
        bindings=new GamepadBindings(intent.getStringArrayExtra("labels"),
            intent.getStringArrayExtra("mappings"),intent.getStringArrayExtra("axes"),saved);
        Arrays.fill(devices,-1);
        int[] slots=intent.getIntArrayExtra("gamepadDeviceIds");
        if (slots!=null) System.arraycopy(slots,0,devices,0,Math.min(slots.length,devices.length));
    }

    public synchronized void resume() {
        if (listening) return;
        listening=true;
        if (manager!=null) manager.registerInputDeviceListener(this,new Handler(Looper.getMainLooper()));
        for (int i=0;i<devices.length;i++)
            if (devices[i]>=0 && InputDevice.getDevice(devices[i])==null) devices[i]=-1;
    }
    public synchronized void pause() {
        if (listening && manager!=null) manager.unregisterInputDeviceListener(this);
        listening=false;
        clear();
    }
    public synchronized void clear() { bindings.release(-1); }
    public synchronized GamepadBindings.Frame snapshot() { return bindings.snapshot(); }

    @Override public void onInputDeviceAdded(int id) { /* Device IDs may be assigned on first input. */ }
    @Override public void onInputDeviceRemoved(int id) {
        Runnable notify=null;
        synchronized (this) {
            for (int i=0;i<devices.length;i++) if (devices[i]==id) {
                devices[i]=-1;
                bindings.release(i);
                notify=onDeviceRemoved;
            }
        }
        if (notify!=null) notify.run();
    }
    @Override public void onInputDeviceChanged(int id) {
        if (!controller(InputDevice.getDevice(id))) onInputDeviceRemoved(id);
    }
    private static boolean controller(InputDevice d) {
        return d!=null && d.getId()>=0 && (d.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
            d.supportsSource(InputDevice.SOURCE_JOYSTICK) || d.supportsSource(InputDevice.SOURCE_DPAD) ||
            d.getControllerNumber()>0);
    }
    private int slot(InputDevice d,boolean padButton) {
        if (!listening || d==null || (!controller(d) && !(padButton && d.getId()>0))) return -1;
        int first=-1;
        for (int i=0;i<devices.length;i++) {
            if (devices[i]==d.getId()) return i;
            if (devices[i]<0 && first<0) first=i;
        }
        if (first>=0) devices[first]=d.getId();
        return first;
    }

    public boolean key(KeyEvent event) {
        int action=event.getAction();
        if (action!=KeyEvent.ACTION_DOWN && action!=KeyEvent.ACTION_UP) return false;
        return key(event.getDeviceId(),event.getKeyCode(),action==KeyEvent.ACTION_DOWN && !event.isCanceled());
    }
    /** Also accepts forwarded NDK key events. Leave system navigation and volume keys alone. */
    public synchronized boolean key(int deviceId,int code,boolean down) {
        // Some controller D-pads have a separate centre button. Leave an unbound
        // centre press available to the menu and to ordinary Android navigation.
        boolean center=code==KeyEvent.KEYCODE_DPAD_CENTER;
        if (!KeyEvent.isGamepadButton(code) && (code<KeyEvent.KEYCODE_DPAD_UP || code>KeyEvent.KEYCODE_DPAD_RIGHT)
                && !(center && customBindings)) return false;
        InputDevice device=InputDevice.getDevice(deviceId);
        int slot=slot(device,KeyEvent.isGamepadButton(code));
        if (slot<0 || (center && !bindings.hasKey(slot,code))) return false;
        // A dual-mode trigger sends a button at the threshold, even when travel is partial.
        if (code==KeyEvent.KEYCODE_BUTTON_L2 || code==KeyEvent.KEYCODE_BUTTON_R2) {
            int axis=code==KeyEvent.KEYCODE_BUTTON_L2 ? MotionEvent.AXIS_LTRIGGER : MotionEvent.AXIS_RTRIGGER;
            int alt=code==KeyEvent.KEYCODE_BUTTON_L2 ? MotionEvent.AXIS_BRAKE : MotionEvent.AXIS_GAS;
            if (device.getMotionRange(axis)!=null || device.getMotionRange(alt)!=null) {
                // Keep the raw key usable for explicit key assignments, without saturating the analog trigger.
                bindings.analogTrigger(slot,axis);
            }
        }
        bindings.key(slot,code,down);
        return true;
    }
    public boolean motion(MotionEvent event) {
        if ((!event.isFromSource(InputDevice.SOURCE_JOYSTICK) && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) ||
            event.getActionMasked()!=MotionEvent.ACTION_MOVE)
            return false;
        return motion(event.getDeviceId(),event,null);
    }
    /** Forwarded NDK axis array indexed by AMOTION_EVENT_AXIS_*. */
    public boolean motion(int deviceId,float[] axes) {
        return axes!=null && motion(deviceId,null,axes);
    }
    private synchronized boolean motion(int deviceId,MotionEvent event,float[] axes) {
        InputDevice device=InputDevice.getDevice(deviceId);
        int slot=slot(device,false);
        if (slot<0) return false;
        for (InputDevice.MotionRange r:device.getMotionRanges()) {
            int axis=r.getAxis();
            if ((!r.isFromSource(InputDevice.SOURCE_JOYSTICK) && !r.isFromSource(InputDevice.SOURCE_GAMEPAD)) ||
                axis<0 || axis>=64 ||
                (axes!=null && axis>=axes.length)) continue;
            float value=event!=null ? event.getAxisValue(axis) : axes[axis];
            if (r.getRange()<=0) continue;
            boolean trigger=axis==MotionEvent.AXIS_LTRIGGER || axis==MotionEvent.AXIS_RTRIGGER ||
                axis==MotionEvent.AXIS_BRAKE || axis==MotionEvent.AXIS_GAS;
            if (trigger) value=(value-r.getMin())/r.getRange();
            else if (r.getMin()<0 && r.getMax()>0) value/=value<0?-r.getMin():r.getMax();
            else value=2*(value-r.getMin())/r.getRange()-1;
            if (Math.abs(value)<=r.getFlat()/r.getRange()) value=0;
            bindings.axis(slot,axis,value);
        }
        bindings.update();
        return true;
    }
}
