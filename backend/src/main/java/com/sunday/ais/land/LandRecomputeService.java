package com.sunday.ais.land;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.function.BooleanSupplier;

@Service
public class LandRecomputeService {
    private final LandMapper mapper;

    public LandRecomputeService(LandMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional
    public Result recompute(String portCode, LocalDate first, LocalDate last, BooleanSupplier leaseValid) {
        int recomputedDays = 0;
        long corridorRows = 0;
        long hubRows = 0;
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            if (!leaseValid.getAsBoolean()) {
                throw new IllegalStateException("Lost land recompute distributed lock lease");
            }
            long cCount = mapper.countCorridorRowsForDate(portCode, day);
            long hCount = mapper.countHubRowsForDate(portCode, day);
            if (cCount > 0 || hCount > 0) {
                recomputedDays += mapper.upsertLandDailyForDate(portCode, day);
                corridorRows += cCount;
                hubRows += hCount;
            }
        }
        return new Result(recomputedDays, corridorRows, hubRows);
    }

    public record Result(int recomputedDays, long corridorRowsScanned, long hubRowsScanned) {}
}
