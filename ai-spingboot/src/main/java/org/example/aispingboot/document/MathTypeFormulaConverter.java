package org.example.aispingboot.document;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
class MathTypeFormulaConverter {
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;
    private static final int MAX_FIELD_LENGTH = 4096;

    private final DocumentProperties properties;
    private final ObjectMapper json;

    record Translation(String display, String text, String latex, String mathml) {}
    record Result(Translation translation, String converter) {}

    Result translate(byte[] ole) {
        if (ole.length == 0) return null;
        byte[] payload = MathTypeSuperscript.nativePayload(ole);
        if (payload == null) return null;
        Translation builtin = MathTypeSuperscript.read(payload);
        Translation external = runConfiguredConverter(payload);
        if (external != null) {
            if (builtin != null) {
                external = new Translation(builtin.display(), builtin.text(), external.latex(), external.mathml());
            }
            return new Result(external, "EXTERNAL");
        }
        return builtin == null ? null : new Result(builtin, "MTEF");
    }

    private Translation runConfiguredConverter(byte[] payload) {
        if (properties.getMathTypeConverter().isBlank()) return null;
        Path directory = null;
        Path input = null;
        Path output = null;
        Process process = null;
        try {
            directory = Files.createTempDirectory("knowledge-mathtype-");
            input = directory.resolve("formula.mtef");
            output = directory.resolve("translation.json");
            Files.write(input, payload);
            var command = new ArrayList<String>();
            command.add(properties.getMathTypeConverter());
            command.addAll(properties.getMathTypeConverterArguments());
            command.add(input.toString());
            command.add(output.toString());
            process = new ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!process.waitFor(properties.getMathTypeTimeoutSeconds(), TimeUnit.SECONDS)
                    || process.exitValue() != 0 || !Files.isRegularFile(output) || Files.size(output) > MAX_OUTPUT_BYTES) {
                return null;
            }
            Translation value = json.readValue(output.toFile(), Translation.class);
            if (value == null || !valid(value.text()) || !valid(value.latex()) || !valid(value.mathml())) return null;
            String display = valid(value.display()) ? value.display().strip() : value.text().strip();
            return new Translation(display, value.text().strip(), value.latex().strip(), value.mathml().strip());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | RuntimeException error) {
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                try {
                    process.waitFor(1, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
            remove(output);
            remove(input);
            remove(directory);
        }
    }

    private boolean valid(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_FIELD_LENGTH;
    }

    private void remove(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // The attempt has already ended and temporary storage cleanup can be retried by the OS.
        }
    }
}
