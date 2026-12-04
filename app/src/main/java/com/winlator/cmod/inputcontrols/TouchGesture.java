package com.winlator.cmod.inputcontrols;

import org.json.JSONException;
import org.json.JSONObject;

/** A touch gesture of a controls profile: N fingers doing an action sends a binding (pressed briefly). */
public class TouchGesture {
    public static final int MAX_FINGERS = 4;

    public enum Action {
        SWIPE_UP, SWIPE_DOWN, SWIPE_LEFT, SWIPE_RIGHT,
        /** Short tap without movement; needs two or more fingers (one finger is the normal click). */
        TAP;

        public String label() {
            switch (this) {
                case SWIPE_UP: return "Swipe up";
                case SWIPE_DOWN: return "Swipe down";
                case SWIPE_LEFT: return "Swipe left";
                case SWIPE_RIGHT: return "Swipe right";
                default: return "Tap";
            }
        }
    }

    private int fingers;
    private Action action;
    private Binding binding;

    public TouchGesture(int fingers, Action action, Binding binding) {
        this.action = action;
        this.binding = binding != null ? binding : Binding.NONE;
        setFingers(fingers);
    }

    public int getFingers() { return fingers; }

    public void setFingers(int fingers) {
        int min = action == Action.TAP ? 2 : 1;
        this.fingers = Math.max(min, Math.min(MAX_FINGERS, fingers));
    }

    public Action getAction() { return action; }

    public void setAction(Action action) {
        this.action = action;
        setFingers(fingers);
    }

    public Binding getBinding() { return binding; }

    public void setBinding(Binding binding) { this.binding = binding != null ? binding : Binding.NONE; }

    public String describe() {
        return fingers + (fingers == 1 ? " finger · " : " fingers · ") + action.label();
    }

    public JSONObject toJSONObject() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("fingers", fingers);
        json.put("action", action.name());
        json.put("binding", binding.name());
        return json;
    }

    public static TouchGesture fromJSONObject(JSONObject json) {
        try {
            return new TouchGesture(json.optInt("fingers", 1), Action.valueOf(json.getString("action")),
                    Binding.fromString(json.optString("binding", "NONE")));
        }
        catch (Exception e) {
            return null;
        }
    }
}
