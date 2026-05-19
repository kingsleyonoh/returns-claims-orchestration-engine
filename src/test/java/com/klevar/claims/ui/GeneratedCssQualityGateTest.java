package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class GeneratedCssQualityGateTest {

    @Test
    void generatedCssKeepsAmberBackgroundUtilitiesSeparateFromSlateTextUtilitiesForDetector() throws Exception {
        List<String> lines = Files.readAllLines(Path.of("src/main/resources/static/css/app.css"));

        assertThat(lines)
                .allSatisfy(line -> assertThat(line.contains("bg-amber-300") && line.contains("text-slate-"))
                        .describedAs("generated CSS line should not combine amber background and slate text utilities")
                        .isFalse());
    }
}
