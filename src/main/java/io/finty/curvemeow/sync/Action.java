package io.finty.curvemeow.sync;

/** Stable protocol identifiers, independent of UI labels and enum order. */
public enum Action {
    VOXEL("voxel"),
    DECAL("decal"),
    APPLY("apply"),
    RESET("reset"),
    SAVE_TEMPLATE("saveTemplate"),
    APPLY_TEMPLATE("applyTemplate"),
    CUT_POSITIVE("cutPositive"),
    CUT_NEGATIVE("cutNegative"),
    BATCH_ADD("batchAdd"),
    SPLIT("split"),
    REBUILD("rebuild"),
    SCAN_VOLUME("scanVolume"),
    VOLUME_CUT("volumeCut"),
    VOLUME_ADD("volumeAdd"),
    VOLUME_UNDO("volumeUndo"),
    CANCEL_VOLUME("cancelVolume"),
    UNDO("undo"),
    UNKNOWN("");

    private final String id;

    Action(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    static Action decode(String name) {
        for (Action action : values()) if (action.id.equals(name)) return action;
        return UNKNOWN;
    }
}
