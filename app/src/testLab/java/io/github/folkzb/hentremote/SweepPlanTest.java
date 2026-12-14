// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.folkzb.hentremote;
import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
public class SweepPlanTest {
    @Test public void preservesWaveformAndNativeCarrierThenTriesOthersWithoutRepeating() {
        var plan = SweepPlan.build(List.of(
            new SweepPlan.Source(0, "ON", "ON", 38000),
            new SweepPlan.Source(1, "OFF", "OFF", 38000),
            new SweepPlan.Source(2, "T", "TOGGLE", 36700)), hz -> hz >= 36000 && hz <= 40000);
        assertEquals(List.of(
            new SweepPlan.Step(0,"ON",38000), new SweepPlan.Step(0,"ON",36000),
            new SweepPlan.Step(0,"ON",40000), new SweepPlan.Step(2,"T",36700),
            new SweepPlan.Step(2,"T",36000), new SweepPlan.Step(2,"T",38000),
            new SweepPlan.Step(2,"T",40000)), plan);
    }
    @Test public void refusesUnsupportedCarriersAndHasFiniteEnd() {
        var sources = List.of(new SweepPlan.Source(1,"T","TOGGLE",38000));
        assertTrue(SweepPlan.build(sources, hz -> false).isEmpty());
        assertEquals(6, SweepPlan.build(sources, hz -> true).size());
        assertEquals(new SweepPlan.Step(1,"T",56000), SweepPlan.build(sources, hz -> true).get(5));
    }
}
