package io.legohunter.bricklink.webgateway.forsale;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.legohunter.bricklink.webgateway.config.ForSaleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps what the gate must not forget across a restart: the suspension and the reads of the budget
 * window. Without it a restart, or a deployment, would open the gate again while BrickLink still refuses.
 */
@Component
public class ForSaleStateStore {

    private static final Logger log = LoggerFactory.getLogger(ForSaleStateStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * @param suspendedUntil until when reads are off, or null
     * @param sent           when each read of the window was sent, oldest first
     */
    public record State(Instant suspendedUntil, List<Instant> sent) {

        public static State empty() {
            return new State(null, List.of());
        }
    }

    /** The file exists but does not hold a state. */
    public static class UnreadableStateException extends RuntimeException {
        public UnreadableStateException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Path file;

    @Autowired
    public ForSaleStateStore(ForSaleProperties properties) {
        this(properties.stateFile().isBlank() ? null : Path.of(properties.stateFile()));
    }

    /** @param file where the state is kept, or null to keep nothing */
    public ForSaleStateStore(Path file) {
        this.file = file;
    }

    /**
     * @return the kept state; an empty one when nothing was kept yet
     * @throws UnreadableStateException if the file exists and cannot be understood
     */
    public State load() {
        if (file == null || !Files.exists(file)) {
            return State.empty();
        }
        try {
            JsonNode json = MAPPER.readTree(Files.readString(file));
            if (json == null || !json.isObject() || !json.path("sent").isArray()) {
                throw new UnreadableStateException("The state file " + file + " does not hold a state", null);
            }
            Instant until = json.hasNonNull("suspendedUntil") ? Instant.parse(json.get("suspendedUntil").asText()) : null;
            List<Instant> sent = new ArrayList<>();
            for (JsonNode at : json.get("sent")) {
                sent.add(Instant.parse(at.asText()));
            }
            sent.sort(null);
            return new State(until, sent);
        } catch (IOException | DateTimeParseException e) {
            throw new UnreadableStateException("The state file " + file + " cannot be read", e);
        }
    }

    /** Writes the state. A failure is logged and not passed on: the gate still holds the state in memory. */
    public void save(State state) {
        if (file == null) {
            return;
        }
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("suspendedUntil", state.suspendedUntil() == null ? null : state.suspendedUntil().toString());
        json.put("sent", state.sent().stream().map(Instant::toString).toList());
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            // Written beside the file and then moved over it, so a crash leaves the old state or the new one.
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, MAPPER.writeValueAsString(json));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("The state of the paced reads could not be written to {}: {}", file, e.toString());
        }
    }
}
