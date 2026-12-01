package com.moddingfromamod.gatec;

import java.util.ArrayList;
import java.util.List;

import com.mojang.math.Transformation;
import com.moddingfromamod.mixin.DisplayPoseInvoker;
import com.moddingfromamod.vanilla.DisplayRig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

/**
 * <b>Does every atom of a rig hold, on the client, the pose the server gave it?</b> For a film's diagnosis (#171, #188):
 * {@code vanillahair} once filmed the hair drawn over the turned face, steady for two seconds with the head at -180,
 * while the stage was lit and the head had turned. A head subtree is rewritten only when the head's angle changes, so a
 * pose write the client never applied would hold that picture for good. Three readings per atom tell where a pose went
 * missing:
 * <ul>
 *   <li>the SERVER's transformation (its entity data, read across threads: a diagnosis only);</li>
 *   <li>the CLIENT's received transformation (its entity data): differs from the server's = a write never arrived;</li>
 *   <li>the CLIENT's drawn target (its render state at the end of its ease): differs from what it received = the
 *       client has the pose and is not drawing it.</li>
 * </ul>
 */
final class RigSync {

    private RigSync() {
    }

    /** One line for the film's diagnosis: how many atoms of the rig owned by {@code base} disagree, and where. */
    static String describe(Minecraft mc, DisplayRig rig) {
        try {
            var server = mc.getSingleplayerServer();
            if (server == null || mc.level == null || rig == null) {
                return "no rig to compare";
            }
            int n = 0;
            List<String> lost = new ArrayList<>();
            List<String> undrawn = new ArrayList<>();
            List<String> turned = new ArrayList<>();
            for (Entity se : rig.displays()) {
                if (!(se instanceof Display sd) || !(mc.level.getEntity(se.getId()) instanceof Display cd)) {
                    continue;
                }
                n++;
                // the atom's own yaw (sent with its moves) turns it as a whole: a stale one faces the part the wrong way
                float yawOff = net.minecraft.util.Mth.wrapDegrees(sd.getYRot() - cd.getYRot());
                if (Math.abs(yawOff) > YAW_TOLERANCE) {
                    turned.add(String.format(java.util.Locale.ROOT, "%d (server %.1f, client %.1f)", se.getId(),
                            sd.getYRot(), cd.getYRot()));
                }
                Transformation onServer = DisplayPoseInvoker.moddingfromamod$createTransformation(sd.getEntityData());
                Transformation received = DisplayPoseInvoker.moddingfromamod$createTransformation(cd.getEntityData());
                if (!same(onServer, received)) {
                    lost.add(se.getId() + " " + diff(onServer, received));
                } else if (cd.renderState() != null
                        && !same(received, cd.renderState().transformation().get(1.0f))) {
                    undrawn.add(se.getId() + " " + diff(received, cd.renderState().transformation().get(1.0f)));
                }
            }
            return n + " atoms: " + lost.size() + " hold a pose the server no longer has (a write never arrived)"
                    + (lost.isEmpty() ? "" : " " + head(lost)) + "; " + undrawn.size()
                    + " received a pose the client is not drawing" + (undrawn.isEmpty() ? "" : " " + head(undrawn))
                    + "; " + turned.size() + " face a yaw the server no longer has" + (turned.isEmpty() ? "" : " " + head(turned));
        } catch (RuntimeException e) {
            return "rig sync unreadable: " + e;
        }
    }

    /**
     * Matrix elements further apart than this disagree. A clip in motion keeps every atom a beat behind the server, which
     * measured 0.001-0.003 on a passing run (an idle sway); a pose that never arrived after a half turn is off by ~2.
     */
    static final float TOLERANCE = 0.05f;
    /** Degrees an atom's client yaw may lag the server's: a move eases over 3 ticks, a turn is tens of degrees. */
    static final float YAW_TOLERANCE = 3f;

    /**
     * Every atom's pose as the server holds it, compactly: its id, its own yaw, and its transformation's rotation as
     * yaw/pitch/roll in degrees. A failing frame's line set beside a passing one says which part was posed differently
     * (#188: the hair over the turned face with every atom's pose and yaw agreeing on both sides).
     */
    static String poses(DisplayRig rig) {
        try {
            StringBuilder b = new StringBuilder();
            for (Entity se : rig.displays()) {
                if (!(se instanceof Display sd)) {
                    continue;
                }
                org.joml.Vector3f e = new Matrix4f(DisplayPoseInvoker.moddingfromamod$createTransformation(sd.getEntityData())
                        .getMatrix()).getNormalizedRotation(new org.joml.Quaternionf()).getEulerAnglesYXZ(new org.joml.Vector3f());
                b.append(b.length() == 0 ? "" : " ").append(String.format(java.util.Locale.ROOT, "%d:%.0f/%.0f,%.0f,%.0f",
                        se.getId(), sd.getYRot(), Math.toDegrees(e.y), Math.toDegrees(e.x), Math.toDegrees(e.z)));
            }
            return b.toString();
        } catch (RuntimeException e) {
            return "poses unreadable: " + e;
        }
    }

    private static boolean same(Transformation a, Transformation b) {
        return new Matrix4f(a.getMatrix()).equals(new Matrix4f(b.getMatrix()), TOLERANCE);
    }

    /** The largest element difference of the two matrices, for scale. */
    private static String diff(Transformation a, Transformation b) {
        Matrix4f x = new Matrix4f(a.getMatrix());
        Matrix4f y = new Matrix4f(b.getMatrix());
        float worst = 0;
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                worst = Math.max(worst, Math.abs(x.get(c, r) - y.get(c, r)));
            }
        }
        return String.format(java.util.Locale.ROOT, "(off by %.3f)", worst);
    }

    private static String head(List<String> ids) {
        return "[" + String.join(", ", ids.subList(0, Math.min(8, ids.size())))
                + (ids.size() > 8 ? ", ... " + (ids.size() - 8) + " more" : "") + "]";
    }
}
