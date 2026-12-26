package com.sunday.ais.analytics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "atlastransit.bootstrap-analytics", havingValue = "true")
public class AnalyticsBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsBootstrapRunner.class);
    private final AnalyticsMapper mapper;
    private final AnalyticsRecomputeService recompute;

    public AnalyticsBootstrapRunner(AnalyticsMapper mapper, AnalyticsRecomputeService recompute) {
        this.mapper = mapper;
        this.recompute = recompute;
    }

    @Override
    public void run(ApplicationArguments args) {
        Map<String, Object> range = mapper.selectLoadedRange();
        if (range == null || range.get("first_date") == null) {
            log.warn("No completed ETL checkpoint; analytics bootstrap skipped");
            return;
        }
        LocalDate first = date(range.get("first_date"));
        LocalDate last = date(range.get("last_date"));
        long started = System.nanoTime();
        for (String portCode : List.of("USLAX", "USNYC", "USHOU")) {
            AnalyticsRecomputeService.Result result = recompute.recompute(portCode, first, last);
            log.info("Analytics bootstrap {}: {} points, {} calls, {} daily rows",
                    portCode, result.scannedPoints(), result.recomputedPortCalls(), result.recomputedDays());
        }
        log.info("Analytics bootstrap complete in {} seconds", (System.nanoTime() - started) / 1_000_000_000);
    }

    private static LocalDate date(Object value) {
        if (value instanceof LocalDate localDate) return localDate;
        if (value instanceof Date date) return date.toLocalDate();
        return LocalDate.parse(value.toString());
    }
}
