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

    @Test
    void generatedCssForcesDarkReadableFormControlsAcrossBrowsers() throws Exception {
        String css = Files.readString(Path.of("src/main/resources/static/css/app.css"));

        assertThat(css).contains("color-scheme:dark");
        assertThat(css).contains("input:-webkit-autofill");
        assertThat(css).contains("-webkit-text-fill-color:#fff");
        assertThat(css).contains("input[type=file]::file-selector-button");
        assertThat(css).contains("background-color:#020617");
    }
}
