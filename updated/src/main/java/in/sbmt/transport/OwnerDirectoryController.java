package in.sbmt.transport;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/owner/directory")
public class OwnerDirectoryController {
    private static final Set<String> STATUSES = Set.of(
            "available", "assigned", "intransit", "maintenance", "unavailable");
    private final JdbcTemplate jdbc;

    public OwnerDirectoryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> list() {
        return Map.of(
                "vehiclesData", jdbc.queryForList("""
                    SELECT id, vehicle_number AS "vehicleNumber", vehicle_type AS "vehicleType",
                           vehicle_capacity AS "vehicleCapacity" FROM vehicles ORDER BY vehicle_number
                    """),
                "driversData", jdbc.queryForList("""
                    SELECT d.id, d.name, d.phone, d.license_number AS "licenseNumber", d.status,
                           d.vehicle_number AS "vehicleNumber", v.vehicle_type AS "vehicleType",
                           v.vehicle_capacity AS "vehicleCapacity"
                    FROM drivers d LEFT JOIN vehicles v ON d.vehicle_number = v.vehicle_number
                    ORDER BY d.name, d.id
                    """),
                "clientsData", jdbc.queryForList("SELECT id, name, phone, email, location FROM clients ORDER BY name, id"));
    }

    @PostMapping("/{kind}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@PathVariable String kind, @RequestBody JsonNode input) {
        try {
            insert(kind, input, false);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This record already exists or its vehicle is unavailable");
        }
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void importBrowserDirectory(@RequestBody JsonNode input) {
        for (String kind : new String[]{"vehicles", "drivers", "clients"}) {
            JsonNode rows = input.path(kind);
            if (!rows.isArray() || rows.size() > 1000) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + kind + " import list");
            }
            for (JsonNode row : rows) insert(kind, row, true);
        }
    }

    @PatchMapping("/drivers/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateDriverStatus(@PathVariable String id, @RequestBody JsonNode input) {
        int updated = jdbc.update("UPDATE drivers SET status = ? WHERE id = ?", status(input), id);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found");
    }

    private void insert(String kind, JsonNode row, boolean importing) {
        String id = field(row, "id", true);
        String conflict = importing ? " ON CONFLICT DO NOTHING" : "";
        switch (kind) {
            case "vehicles" -> jdbc.update("""
                    INSERT INTO vehicles (id, vehicle_number, vehicle_type, vehicle_capacity)
                    VALUES (?, ?, ?, ?)
                    """ + conflict, id, registration(row, true), field(row, "vehicleType", true), capacity(row));
            case "drivers" -> {
                String registration = registration(row, false);
                jdbc.update("""
                    INSERT INTO drivers (id, name, phone, license_number, vehicle_number, status)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """ + conflict, id, field(row, "name", true), field(row, "phone", true),
                        field(row, "licenseNumber", true), registration.isEmpty() ? null : registration, status(row));
            }
            case "clients" -> jdbc.update("""
                    INSERT INTO clients (id, name, phone, email, location) VALUES (?, ?, ?, ?, ?)
                    """ + conflict, id, field(row, "name", true), field(row, "phone", true),
                    field(row, "email", false), field(row, "location", false));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown directory");
        }
    }

    private String registration(JsonNode row, boolean required) {
        return field(row, "vehicleNumber", required).toUpperCase(Locale.ROOT);
    }

    private String field(JsonNode row, String key, boolean required) {
        String value = row.path(key).asText("").strip();
        if (value.length() > 100 || (required && value.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + key);
        }
        return value;
    }

    private BigDecimal capacity(JsonNode row) {
        try {
            BigDecimal value = new BigDecimal(field(row, "vehicleCapacity", true)).setScale(2, RoundingMode.UNNECESSARY);
            if (value.signum() <= 0 || value.precision() > 12) throw new ArithmeticException();
            return value;
        } catch (NumberFormatException | ArithmeticException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid vehicle capacity");
        }
    }

    private String status(JsonNode row) {
        String value = field(row, "status", true);
        if (!STATUSES.contains(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid driver status");
        }
        return value;
    }
}