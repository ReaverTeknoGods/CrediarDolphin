package com.teknogods.input;

import java.util.*;

/** TPUI controller bindings independent of Android framework and cabinet wire formats. */
public final class GamepadBindings {
    static final int SLOTS = 16;
    // Android KeyEvent / MotionEvent numbers. Keep the decoder runnable in a host JVM.
    private static final int UP=19, DOWN=20, LEFT=21, RIGHT=22, START=108, SELECT=109;
    private static final int[] BUTTONS = {96,97,99,100,102,103,104,105,106,107};
    private static final int X=0, Y=1, Z=11, RX=12, RY=13, RZ=14, HAT_X=15, HAT_Y=16,
            LT=17, RT=18, GAS=22, BRAKE=23;
    private static final int REVERSE=1, FULL=2, HALF=4, EXACT_HAT=8;
    private static final int AXES=64, KEYS=512;
    private static final float DEADZONE=.12f;

    public static final class Frame {
        private final Map<String,Integer> index;
        private final float[] values;
        private Frame(Map<String,Integer> index, float[] values) {
            this.index=index;
            this.values=values;
        }
        /** Signed, centered cabinet axis. */
        public float axis(String mapping) {
            Integer i=index.get(mapping);
            return i==null ? 0 : values[i];
        }
        public float pedal(String mapping) { return Math.max(0,axis(mapping)); }
        public boolean active(String mapping) { return axis(mapping)!=0; }
        public boolean pressed(String mapping) { return Math.abs(axis(mapping))>=.5f; }
    }

    private static final class Pad {
        final boolean[] keys=new boolean[KEYS], available=new boolean[AXES];
        final float[] axes=new float[AXES];
        final boolean[] analogTrigger=new boolean[2];
        int hat() {
            return (axes[HAT_X]>.5f?2:axes[HAT_X]<-.5f?8:0) |
                   (axes[HAT_Y]>.5f?4:axes[HAT_Y]<-.5f?1:0);
        }
        boolean key(int code) {
            if (keys[code]) return true;
            int bit=code==UP?1:code==RIGHT?2:code==DOWN?4:code==LEFT?8:0;
            return (hat() & bit)!=0;
        }
        float canonical(int code) {
            if (code==LT || code==RT) {
                int other=code==LT?BRAKE:GAS;
                // Some controllers send a button as well as the analog trigger.
                if (available[code]) return axes[code];
                if (available[other]) return axes[other];
                return !analogTrigger[code-LT] && keys[code==LT?104:105] ? 1 : 0;
            }
            if (code==Z && !available[Z]) return axes[RX];
            if (code==RZ && !available[RZ]) return axes[RY];
            return axes[code];
        }
    }

    private static final class Rule {
        final int index,slot,code,direction,flags,target;
        final String kind;
        final boolean pedal,analog;
        boolean wasDown;
        Rule(int index, int slot, String kind, int code, int direction, int flags, int target,
             boolean pedal, boolean analog) {
            this.index=index; this.slot=slot; this.kind=kind; this.code=code;
            this.direction=direction; this.flags=flags; this.target=target;
            this.pedal=pedal; this.analog=analog;
        }
        float read(Pad pad) {
            boolean digital=kind.equals("key") || kind.equals("hat");
            float v;
            if (kind.equals("key")) v=pad.key(code)?1:0;
            else if (kind.equals("hat")) v=((flags & EXACT_HAT)!=0 ? pad.hat()==code : (pad.hat()&code)==code)?1:0;
            else {
                if (kind.equals("raw") && !pad.available[code]) return 0;
                v=kind.equals("raw") ? pad.axes[code] : pad.canonical(code);
            }
            boolean reverse=(flags & REVERSE)!=0;
            if (digital) return v*(target==0?1:target);
            if (pedal) {
                boolean trigger=code==LT || code==RT || code==GAS || code==BRAKE;
                if (!trigger && ((flags & FULL)!=0 || (kind.equals("raw") && (flags & HALF)==0))) {
                    if (!pad.available[code]) return 0;
                    v=(1+v)/2;
                    if ((flags & FULL)==0) reverse=direction<0;
                } else if (!trigger) v=Math.max(0,direction<0?-v:v);
                if (reverse) v=1-v;
                return v<.03f?0:v;
            }
            if (reverse) v=-v;
            if (!analog || target!=0) {
                float travel=direction==0 ? Math.abs(v) : v*direction;
                return travel>=.5f ? (target==0?1:target) : 0;
            }
            float magnitude=Math.max(0,(Math.abs(v)-DEADZONE)/(1-DEADZONE));
            return Math.copySign(magnitude,v);
        }
    }

    private final Pad[] pads=new Pad[SLOTS];
    private final Map<String,Integer> index=new HashMap<>();
    private final List<Rule> rules=new ArrayList<>();
    private final float[] held, taps;
    private Frame cached;
    private boolean hasWheel, hasGears;

    /** labels/mappings/axes are the existing TPUI cabinet layout. A supplied map fully replaces presets. */
    public GamepadBindings(String[] labels, String[] mappings, String[] axes, String[] bindings) {
        Map<String,String> types=new HashMap<>();
        if (mappings!=null) for (int n=0;n<mappings.length;n++)
            types.put(mappings[n],field(axes,n));
        if (bindings!=null && bindings.length!=0) {
            for (String row:bindings) {
                if (row==null) continue;
                String[] parts=row.split("\\|",-1);
                if (parts.length!=7) continue;
                try {
                    add(parts[0],types.get(parts[0]),Integer.parseInt(parts[1]),parts[2],
                        Integer.parseInt(parts[3]),Integer.parseInt(parts[4]),
                        Integer.parseInt(parts[5]),Integer.parseInt(parts[6]));
                } catch (NumberFormatException ignored) { /* A stale binding must not prevent launching. */ }
            }
        } else if (mappings!=null) {
            hasWheel=types.containsValue("Wheel");
            hasGears=labels!=null && Arrays.asList(labels).contains("Gear 1");
            for (int n=0;n<mappings.length;n++) defaults(field(labels,n),field(mappings,n),field(axes,n));
        }
        held=new float[index.size()];
        taps=new float[index.size()];
    }
    private static String field(String[] fields,int n) {
        return fields==null || fields.length<=n || fields[n]==null ? "" : fields[n];
    }
    private void add(String key,String type,int slot,String kind,int code,int direction,int flags,int target) {
        if (key.isEmpty() || slot<0 || slot>=SLOTS || code<0 || direction<-1 || direction>1 ||
                target<-1 || target>1 || flags<0 || flags>15) return;
        switch (kind) {
            case "key": if (code>=KEYS) return; break;
            case "hat": if (code==0 || code>15) return; break;
            case "raw": case "axis": if (code>=AXES) return; break;
            default: return;
        }
        int i=index.computeIfAbsent(key,k->index.size());
        boolean pedal="Gas".equals(type) || "Brake".equals(type);
        boolean analog=key.startsWith("Analog") || (type!=null && !type.isEmpty() && !"None".equals(type));
        // Android stick Y increases down. TPUI's canonical joystick Y increases up.
        // Raw bindings carry their own reverse flag, and light-gun Y is a screen coordinate.
        if (kind.equals("axis") && (code==Y || code==RZ) && analog && !pedal && target==0 &&
                !"AnalogJoystickReverse".equals(type)) flags ^= REVERSE;
        rules.add(new Rule(i,slot,kind,code,direction,flags,target,pedal,analog));
    }
    private void defaults(String label,String mapping,String type) {
        String key=mapping.startsWith("JvsTwo") ? mapping.substring(6) : mapping;
        int slot=key.startsWith("P2") || key.equals("Coin2") ? 1 : 0;
        if (mapping.startsWith("JvsTwo")) slot+=2;
        if (label.matches("P[1-8] .*")) slot=label.charAt(1)-'1';
        if (label.matches("Player [1-8] .*")) slot=label.charAt(7)-'1';
        if (label.matches("Seat [1-8] .*")) slot=label.charAt(5)-'1';
        // Single-player twin-stick cabinets may use the second player's input bank.
        if (label.startsWith("Right Stick") || label.equals("Right Shot") || label.equals("Right Dash")) slot=0;
        if (key.startsWith("Analog")) {
            boolean vertical=type.equals("AnalogJoystickY") || type.equals("AnalogJoystickReverse");
            boolean extra=label.startsWith("Right Stick") || label.equals("Turret") ||
                (hasWheel && (label.equals("Analog X") || label.equals("Analog Y")));
            int code=type.equals("Gas")?RT:type.equals("Brake")?LT:
                vertical?(extra?RZ:Y):(extra?Z:X);
            if (label.equals("Handbrake Axis")) return; // The separate handbrake button already covers this.
            add(mapping,type,slot,"axis",code,1,0,0);
            if (type.equals("Wheel") && !hasGears) {
                add(mapping,type,slot,"key",LEFT,0,0,-1);
                add(mapping,type,slot,"key",RIGHT,0,0,1);
            }
            return;
        }
        int code;
        if (label.equals("Right Shot")) code=103;
        else if (label.equals("Right Dash")) code=100;
        else if (label.matches("Gear [1-4]")) {
            slot=0;
            code=new int[]{UP,DOWN,LEFT,RIGHT}[label.charAt(5)-'1'];
        } else if (key.startsWith("Coin")) code=SELECT;
        else if (key.matches("P[1-8]Button.*")) {
            String button=key.substring(8);
            switch (button) {
                case "Start": code=START; break;
                case "Up": code=UP; break;
                case "Down": code=DOWN; break;
                case "Left": code=LEFT; break;
                case "Right": code=RIGHT; break;
                default:
                    if (!button.matches("[1-9]|10")) return;
                    code=BUTTONS[Integer.parseInt(button)-1];
            }
            if (code>=UP && code<=RIGHT) {
                boolean vertical=code==UP || code==DOWN;
                boolean right=label.contains("Right Stick");
                add(mapping,type,slot,"axis",vertical?(right?RZ:Y):(right?Z:X),code==UP || code==LEFT?-1:1,0,0);
                if (right) return;
            }
        } else return;
        add(mapping,type,slot,"key",code,0,0,0);
    }

    void analogTrigger(int slot,int axis) { device(slot).analogTrigger[axis-LT]=true; }
    boolean hasKey(int slot,int code) {
        for (Rule r:rules)
            if (r.slot==slot && r.kind.equals("key") && r.code==code) return true;
        return false;
    }
    public void key(int slot,int code,boolean down) {
        if (slot<0 || slot>=SLOTS || code<0 || code>=KEYS) return;
        device(slot).keys[code]=down;
        update();
    }
    /** Supply one batch of Android axes normalized to -1..1 (triggers 0..1), then update(). */
    public void axis(int slot,int code,float value) {
        if (slot<0 || slot>=SLOTS || code<0 || code>=AXES || !Float.isFinite(value)) return;
        Pad p=device(slot);
        p.axes[code]=Math.max(-1,Math.min(1,value));
        p.available[code]=true;
    }
    private Pad device(int slot) {
        if (pads[slot]==null) pads[slot]=new Pad();
        return pads[slot];
    }
    public void update() {
        Arrays.fill(held,0);
        for (Rule r:rules) {
            Pad pad=pads[r.slot];
            float v=pad==null ? 0 : r.read(pad);
            if (Math.abs(v)>Math.abs(held[r.index])) held[r.index]=v;
            // Keep a short press for one frame without extending a previously sampled hold.
            // A physical button is still digital when mapped to a pedal or steering.
            if (v!=0 && !r.wasDown && (!r.analog || r.target!=0 || r.kind.equals("key") || r.kind.equals("hat")))
                taps[r.index]=v;
            r.wasDown=v!=0;
        }
        cached=null;
    }
    public void release(int slot) {
        if (slot<0) {
            Arrays.fill(pads,null);
            Arrays.fill(taps,0);
        } else if (slot<SLOTS) {
            pads[slot]=null;
            for (Rule r:rules) if (r.slot==slot) taps[r.index]=0;
        }
        update();
    }
    public Frame snapshot() {
        if (cached!=null) return cached;
        float[] frame=held.clone();
        boolean transientTap=false;
        for (int i=0;i<frame.length;i++) if (taps[i]!=0 && frame[i]==0) {
            frame[i]=taps[i];
            transientTap=true;
        }
        Arrays.fill(taps,0);
        Frame result=new Frame(index,frame);
        if (!transientTap) cached=result;
        return result;
    }
}
