// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.folkzb.hentremote;

import static org.junit.Assert.*;
import android.os.Looper;
import java.time.Duration;
import org.robolectric.Shadows;
import java.util.concurrent.atomic.AtomicInteger;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en")
public class LabActivityTest {
    @Test public void loadsBatchAndKeepsPositionAfterRecreation() {
        try (var controller = Robolectric.buildActivity(LabActivity.class)) {
            LabActivity app = controller.setup().get();
            View root = app.findViewById(android.R.id.content);
            assertNotNull(find(root, "A01-ON · Coolix"));
            assertNotNull(find(root, "Batch A · 1 of 25"));
            View next = find(root, "Next");
            assertNotNull(next);
            next.performClick();
            assertNotNull(find(root, "A01-OFF · Coolix"));
            app = controller.recreate().get();
            assertNotNull(find(app.findViewById(android.R.id.content), "A01-OFF · Coolix"));
        }
    }

    @Test public void opensExtendedBatchAndSkipsOffSignal() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lab", Context.MODE_PRIVATE)
            .edit().putInt("batch", 1).commit();
        try (var controller = Robolectric.buildActivity(LabActivity.class)) {
            View root = controller.setup().get().findViewById(android.R.id.content);
            assertNotNull(find(root, "B01-ON · Amcor"));
            assertNotNull(find(root, "Batch B · 1 of 47"));
            View skip = find(root, "Skip to next ON or toggle");
            assertNotNull(skip);
            skip.performClick();
            assertNotNull(find(root, "B02-ON · Carrier 64"));
        }
    }

    public static class EmittingLab extends LabActivity {
        final AtomicInteger calls = new AtomicInteger();
        volatile int hz;
        volatile boolean fail;
        @Override protected Transport createTransport() {
            return new Transport() {
                public boolean available() { return true; }
                public boolean supports(int value) { return value >= 30000 && value <= 56000; }
                public void transmit(int value, int[] pattern) {
                    hz = value; calls.incrementAndGet();
                    if (fail) throw new IllegalStateException("Test transmission failure");
                }
            };
        }
    }

    private static void awaitText(View root, String text) throws Exception {
        long end = System.nanoTime() + 3_000_000_000L;
        while (System.nanoTime() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (find(root, text) != null) return;
            Thread.sleep(10);
        }
        fail("Timed out waiting for " + text);
    }

    @Test public void scanStopsOnReactionAndRepeatsExactCarrier() throws Exception {
        try (var c = Robolectric.buildActivity(EmittingLab.class).setup()) {
            var app = c.get();
            View root = app.findViewById(android.R.id.content);
            find(root, "Start / resume automatic scan").performClick();
            awaitText(root, "Signal sent. What did the AC do?");
            assertEquals(1, app.calls.get());
            assertEquals(38000, app.hz);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
            awaitText(root, "Signal sent. What did the AC do?");
            assertEquals(2, app.calls.get());
            assertEquals(30000, app.hz);
            find(root, "Reacted — stop").performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
            assertEquals(2, app.calls.get());
            assertTrue(app.getSharedPreferences("lab", Context.MODE_PRIVATE)
                .contains("reaction_A01-ON@30000"));
            find(root, "Repeat last signal").performClick();
            awaitText(root, "Candidate saved: A01-ON @ 30000 Hz. Repeat to confirm; copy results to share.");
            assertEquals(3, app.calls.get());
            assertEquals(30000, app.hz);
        }
    }

    @Test public void leavingScreenPausesAndRecreationResumesAtNextStep() throws Exception {
        try (var c = Robolectric.buildActivity(EmittingLab.class).setup()) {
            View root = c.get().findViewById(android.R.id.content);
            find(root, "Start / resume automatic scan").performClick();
            awaitText(root, "Signal sent. What did the AC do?");
            c.pause();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
            assertEquals(1, c.get().calls.get());
            c.resume().recreate();
            root = c.get().findViewById(android.R.id.content);
            assertNotNull(find(root, "Scan paused · 1/78 sent"));
            find(root, "Start / resume automatic scan").performClick();
            awaitText(root, "Signal sent. What did the AC do?");
            assertEquals(30000, c.get().hz);
        }
    }

    @Test public void transmissionFailureStopsWithoutAdvancing() throws Exception {
        try (var c = Robolectric.buildActivity(EmittingLab.class).setup()) {
            c.get().fail = true;
            View root = c.get().findViewById(android.R.id.content);
            find(root, "Start / resume automatic scan").performClick();
            awaitText(root, "The phone could not send the signal");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
            assertEquals(1, c.get().calls.get());
            assertEquals(0, c.get().getSharedPreferences("lab", Context.MODE_PRIVATE)
                .getInt("sweep_next_A", 0));
        }
    }

    private static View find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
