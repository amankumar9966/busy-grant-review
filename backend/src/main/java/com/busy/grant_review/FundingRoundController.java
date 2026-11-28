package com.busy.grant_review;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FundingRoundController {

    private final JdbcClient jdbc;

    public FundingRoundController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/funding-rounds")
    public List<FundingRoundOption> listFundingRounds() {
        return jdbc.sql("SELECT id, name FROM funding_rounds ORDER BY name")
                .query((row, rowNumber) -> new FundingRoundOption(
                        row.getLong("id"),
                        row.getString("name")))
                .list();
    }

    public record FundingRoundOption(long id, String name) {}
}