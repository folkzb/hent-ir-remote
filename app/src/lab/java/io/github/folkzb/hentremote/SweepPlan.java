// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.folkzb.hentremote;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Deterministic order, so a saved cursor resumes without losing a candidate. */
final class SweepPlan {
    interface CarrierSupport { boolean allows(int hz); }
    record Source(int index, String id, String action, int nativeHz) {}
    record Step(int index, String id, int hz) {}
    private static final int[] CARRIERS = {30000, 33000, 36000, 38000, 40000, 56000};

    static List<Integer> frequencies(int nativeHz, CarrierSupport supported) {
        LinkedHashSet<Integer> values = new LinkedHashSet<>();
        if (supported.allows(nativeHz)) values.add(nativeHz);
        for (int hz : CARRIERS) if (supported.allows(hz)) values.add(hz);
        return new ArrayList<>(values);
    }

    static List<Step> build(List<Source> sources, CarrierSupport supported) {
        List<Step> steps = new ArrayList<>();
        // Change the carrier for a given waveform before moving to the next waveform.
        for (Source source : sources) {
            if (source.action().equals("OFF")) continue;
            for (int hz : frequencies(source.nativeHz(), supported))
                steps.add(new Step(source.index(), source.id(), hz));
        }
        return steps;
    }
}
