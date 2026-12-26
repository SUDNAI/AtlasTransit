package com.sunday.ais.analytics;

import com.sunday.ais.analytics.engine.PortCallStateMachine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PortCallStateMachineTests {
    private static final Instant ZERO = Instant.parse("2024-07-01T00:00:00Z");

    @Test
    void anchorThenBerth() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "ANCHORAGE", 0.4f);
        feed(machine, 30, "ANCHORAGE", null);
        feed(machine, 40, "BERTH_AREA", 0.2f);
        feed(machine, 100, "BERTH_AREA", 0.1f);
        var call = machine.finish().get(0);
        assertThat(call.stayType()).isEqualTo("ANCHOR_AND_BERTH");
        assertThat(call.anchorageWaitMin()).isEqualTo(30);
        assertThat(call.berthStayMin()).isEqualTo(60);
        assertThat(call.totalStayMin()).isEqualTo(100);
        assertThat(call.pointCount()).isEqualTo(4);
    }

    @Test
    void directBerth() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "BERTH_AREA", 0.1f);
        feed(machine, 60, "BERTH_AREA", 0.1f);
        var call = machine.finish().get(0);
        assertThat(call.stayType()).isEqualTo("DIRECT_BERTH");
        assertThat(call.anchorageWaitMin()).isZero();
        assertThat(call.berthStayMin()).isEqualTo(60);
    }

    @Test
    void anchorOnly() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "ANCHORAGE", null);
        feed(machine, 30, "ANCHORAGE", 0.9f);
        var call = machine.finish().get(0);
        assertThat(call.stayType()).isEqualTo("ANCHOR_ONLY");
        assertThat(call.anchorageWaitMin()).isEqualTo(30);
    }

    @Test
    void shortSameZoneSignalGapMergesRun() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "ANCHORAGE", 0.1f);
        feed(machine, 20, "ANCHORAGE", 0.1f);
        feed(machine, 100, "ANCHORAGE", 0.1f);
        feed(machine, 130, "ANCHORAGE", 0.1f);
        var call = machine.finish().get(0);
        assertThat(call.anchorageWaitMin()).isEqualTo(130);
        assertThat(call.stayType()).isEqualTo("ANCHOR_ONLY");
    }

    @Test
    void gapLongerThanSixHoursSplitsCalls() {
        PortCallStateMachine machine = new PortCallStateMachine();
        List<PortCallStateMachine.PortCall> calls = new ArrayList<>();
        calls.addAll(feed(machine, 0, "ANCHORAGE", 0f));
        calls.addAll(feed(machine, 30, "ANCHORAGE", 0f));
        calls.addAll(feed(machine, 391, "ANCHORAGE", 0f));
        calls.addAll(feed(machine, 421, "ANCHORAGE", 0f));
        calls.addAll(machine.finish());
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).enteredAt()).isEqualTo(ZERO);
        assertThat(calls.get(1).enteredAt()).isEqualTo(ZERO.plusSeconds(391 * 60));
    }

    @Test
    void unqualifiedStopsAndPortExitDoNotCreateCall() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "ANCHORAGE", 1.0f);
        feed(machine, 35, "ANCHORAGE", 1.0f);
        assertThat(feed(machine, 36, null, 0f)).isEmpty();
        assertThat(machine.finish()).isEmpty();
        assertThat(machine.drainConfirmedStays()).isEmpty();
    }

    @Test
    void confirmedStaysExcludeShortRuns() {
        PortCallStateMachine machine = new PortCallStateMachine();
        feed(machine, 0, "ANCHORAGE", 0f);
        feed(machine, 20, "ANCHORAGE", 0f);
        feed(machine, 21, "PORT_BOUNDARY", 2f);
        assertThat(machine.drainConfirmedStays()).isEmpty();
        feed(machine, 30, "BERTH_AREA", 0f);
        feed(machine, 90, "BERTH_AREA", 0f);
        machine.finish();
        assertThat(machine.drainConfirmedStays()).singleElement()
                .satisfies(stay -> assertThat(stay.kind()).isEqualTo("BERTHED"));
    }

    private List<PortCallStateMachine.PortCall> feed(PortCallStateMachine machine,
                                                     int minute, String zone, Float sog) {
        return machine.accept(new PortCallStateMachine.Point(ZERO.plusSeconds(minute * 60L), zone, sog));
    }
}
