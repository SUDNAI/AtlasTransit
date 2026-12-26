package com.sunday.ais.analytics.engine;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A deterministic, database independent detector for one vessel in one port. */
public final class PortCallStateMachine {
    public record Point(Instant time, String zoneType, Float sog) {}

    public record PortCall(Instant enteredAt, Instant exitedAt, int anchorageWaitMin,
                           int berthStayMin, int totalStayMin, String stayType, int pointCount) {}
    public record ConfirmedStay(Instant start, Instant end, String kind) {}

    private Instant enteredAt;
    private Instant lastAt;
    private Instant runStart;
    private Instant runLast;
    private String runKind;
    private int anchorageMinutes;
    private int berthMinutes;
    private int pointCount;
    private final List<ConfirmedStay> confirmedStays = new ArrayList<>();

    public List<ConfirmedStay> drainConfirmedStays() {
        List<ConfirmedStay> result = List.copyOf(confirmedStays);
        confirmedStays.clear();
        return result;
    }

    public List<PortCall> accept(Point point) {
        if (point == null || point.time() == null) {
            throw new IllegalArgumentException("point and time are required");
        }
        if (lastAt != null && point.time().isBefore(lastAt)) {
            throw new IllegalArgumentException("points must be ordered by time");
        }
        List<PortCall> completed = new ArrayList<>(1);
        if (enteredAt != null && lastAt != null
                && Duration.between(lastAt, point.time()).compareTo(Duration.ofMinutes(360)) > 0) {
            close(completed);
        }
        if (point.zoneType() == null) {
            close(completed);
            return completed;
        }

        if (enteredAt == null) {
            enteredAt = point.time();
        }
        String kind = qualifyingKind(point);
        if (runKind != null && (!runKind.equals(kind)
                || Duration.between(runLast, point.time()).compareTo(Duration.ofMinutes(120)) >= 0)) {
            finishRun();
        }
        if (kind != null) {
            if (runKind == null) {
                runKind = kind;
                runStart = point.time();
            }
            runLast = point.time();
        }
        lastAt = point.time();
        pointCount++;
        return completed;
    }

    public List<PortCall> finish() {
        List<PortCall> completed = new ArrayList<>(1);
        close(completed);
        return completed;
    }

    private String qualifyingKind(Point point) {
        float speed = point.sog() == null ? 0 : point.sog();
        if ("BERTH_AREA".equals(point.zoneType()) && speed < 0.5f) {
            return "BERTHED";
        }
        if ("ANCHORAGE".equals(point.zoneType()) && speed < 1.0f) {
            return "ANCHORED";
        }
        return null;
    }

    private void finishRun() {
        if (runKind == null) {
            return;
        }
        long minutes = Duration.between(runStart, runLast).toMinutes();
        if ("ANCHORED".equals(runKind) && minutes >= 30) {
            anchorageMinutes += (int) minutes;
            confirmedStays.add(new ConfirmedStay(runStart, runLast, runKind));
        } else if ("BERTHED".equals(runKind) && minutes >= 60) {
            berthMinutes += (int) minutes;
            confirmedStays.add(new ConfirmedStay(runStart, runLast, runKind));
        }
        runKind = null;
        runStart = null;
        runLast = null;
    }

    private void close(List<PortCall> completed) {
        if (enteredAt == null) {
            return;
        }
        finishRun();
        String stayType = berthMinutes >= 60
                ? (anchorageMinutes >= 30 ? "ANCHOR_AND_BERTH" : "DIRECT_BERTH")
                : (anchorageMinutes >= 30 ? "ANCHOR_ONLY" : null);
        if (stayType != null) {
            int total = (int) Duration.between(enteredAt, lastAt).toMinutes();
            completed.add(new PortCall(enteredAt, lastAt, anchorageMinutes,
                    berthMinutes, total, stayType, pointCount));
        }
        enteredAt = null;
        lastAt = null;
        runStart = null;
        runLast = null;
        runKind = null;
        anchorageMinutes = 0;
        berthMinutes = 0;
        pointCount = 0;
    }
}
