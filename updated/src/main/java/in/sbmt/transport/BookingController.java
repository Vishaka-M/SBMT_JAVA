package in.sbmt.transport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
public class BookingController {
 private final BookingRepository repo;
 private final ObjectMapper mapper;
 private static final Set<String> STATUSES = Set.of("Pending", "Assigned", "In Transit", "Delivered", "Cancelled");

 BookingController(BookingRepository repo, ObjectMapper mapper) {
  this.repo = repo;
  this.mapper = mapper;
 }

 @PostMapping("/api/bookings")
 @ResponseStatus(HttpStatus.CREATED)
 public JsonNode customerCreate(@RequestBody JsonNode input) {
  ObjectNode data = createData(input, false);
  saveNew(data);
  return data;
 }

 @PostMapping("/api/owner/bookings")
 @ResponseStatus(HttpStatus.CREATED)
 public JsonNode ownerCreate(@RequestBody JsonNode input) {
  ObjectNode data = createData(input, true);
  saveNew(data);
  return data;
 }

 @GetMapping("/api/owner/bookings")
 public List<JsonNode> all() {
  return repo.findAll().stream().map(b -> read(b.payload)).toList();
 }

 @Transactional
 @PutMapping("/api/owner/bookings/{id}")
 public JsonNode update(@PathVariable String id, @RequestBody JsonNode incoming) {
  Booking booking = repo.findForUpdate(id)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
  if (!incoming.isObject()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected JSON object");
  ObjectNode data = ((ObjectNode) incoming).deepCopy();
  String status = required(data, "status", 40);
  if (!STATUSES.contains(status))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid status");

  // Keep original customer identity, ID and creation timestamp authoritative.
  JsonNode original = read(booking.payload);
  data.put("shipmentId", id);
  data.put("customerName", booking.customerName);
  data.put("customerPhone", booking.customerPhone);
  data.put("customerEmail", booking.customerEmail == null ? "" : booking.customerEmail);
  if (original.has("timestamp")) data.set("timestamp", original.get("timestamp"));
  if (original.has("orderDate")) data.set("orderDate", original.get("orderDate"));
  data.remove("customerPayments");
  if (original.path("customerPayments").isArray()) {
   data.set("customerPayments", original.path("customerPayments"));
   syncLedgerStatus(data);
  }
  validatePayloadSize(data);


  booking.status = status;
  booking.payload = data.toString();
  repo.save(booking);
  return data;
 }

 @Transactional
 @PostMapping("/api/owner/bookings/{id}/customer-payments")
 public JsonNode recordCustomerPayment(@PathVariable String id, @RequestBody JsonNode input) {
  Booking booking = repo.findForUpdate(id)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
  if ("Cancelled".equals(booking.status))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cancelled orders cannot receive payments");
  ObjectNode data = (ObjectNode) read(booking.payload);
  String entryId = required(input, "id", 36);
  try { UUID.fromString(entryId); }
  catch (IllegalArgumentException e) {
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment entry ID");
  }
  var payments = data.withArray("customerPayments");
for (JsonNode entry : payments) {
        if (entryId.equals(entry.path("id").asText())) return data;
  }

BigDecimal amount = money(input, "amount");
BigDecimal charge = money(data, "amount");
BigDecimal collected = collected(data);
  if ((payments.isEmpty() && "paid".equalsIgnoreCase(data.path("paymentStatus").asText()))
        || amount.signum() <= 0 || collected.add(amount).compareTo(charge) > 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment must be positive and cannot exceed the balance");

String date = required(input, "date", 10);
  try { LocalDate.parse(date); }
        catch (java.time.DateTimeException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment date");
  }
String method = required(input, "method", 20);
  if (!Set.of("Cash", "UPI", "Bank transfer", "Card", "Other").contains(method))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment method");

  payments.addObject().put("id", entryId).put("amount", amount).put("date", date)
      .put("method", method).put("reference", optional(input, "reference", 100));
syncLedgerStatus(data);
validatePayloadSize(data);
booking.payload = data.toString();
  repo.save(booking);
  return data;
 }

private BigDecimal collected(JsonNode data) {
 BigDecimal total = money(data, "advancePaid");
 for (JsonNode entry : data.path("customerPayments")) total = total.add(money(entry, "amount"));
 return total;
}

private void syncLedgerStatus(ObjectNode data) {
 BigDecimal received = collected(data);
 int compared = received.compareTo(money(data, "amount"));
 if (compared > 0)
  throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Charge cannot be lower than recorded payments");
 data.put("paymentStatus", compared == 0 ? "paid" : "Partially Paid");
}

private BigDecimal money(JsonNode data, String key) {
 try {
  BigDecimal value = new BigDecimal(data.path(key).asText("0"))
          .setScale(2, java.math.RoundingMode.UNNECESSARY);
  if (value.signum() < 0 || value.precision() > 14) throw new ArithmeticException();
  return value;
 } catch (ArithmeticException | NumberFormatException e) {
  throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + key);
 }
}

private void validatePayloadSize(ObjectNode data) {
 String json = data.toString();
 if (json.codePointCount(0, json.length()) > 12000)
  throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Booking record is full");
}

@DeleteMapping("/api/owner/bookings/{id}")
@ResponseStatus(HttpStatus.NO_CONTENT)
public void delete(@PathVariable String id) {
 Booking booking = repo.findById(id)
         .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
 repo.delete(booking);
}

private ObjectNode createData(JsonNode input, boolean owner) {
 if (!input.isObject()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected JSON object");
 required(input, "customerName", 100);
 required(input, "customerPhone", 30);
 required(input, "fromAddress", 1000);
 required(input, "toAddress", 1000);
 required(input, "vehicleType", 100);
 if (!owner) required(input, "deliveryDate", 40);
 optional(input, "customerEmail", 150);

 ObjectNode data = ((ObjectNode) input).deepCopy();
 if (!owner) {
  data.retain("customerName", "customerPhone", "customerEmail", "companyName",
      "fromAddress", "toAddress", "deliveryDate", "vehicleType", "vehicleCapacity",
      "materialType", "specialInstructions", "paymentMethod", "customerProposedPrice");
  data.put("amount", 0);
 }
 data.remove("customerPayments");
 String id = "SBT-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
 Instant now = Instant.now();
 data.put("shipmentId", id);
 data.put("status", "Pending");
 data.put("timestamp", now.toEpochMilli());
 data.put("orderDate", DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
         .withZone(ZoneId.of("Asia/Kolkata")).format(now));
 if (!owner) data.put("paymentStatus", "Pending");
 return data;
}

private void saveNew(ObjectNode data) {
 String id = data.path("shipmentId").asText();
 Booking booking = new Booking(id, data.path("customerName").asText(),
         data.path("customerPhone").asText(), data.path("customerEmail").asText(""), data.toString());
 repo.save(booking);
}

private JsonNode read(String json) {
 try { return mapper.readTree(json); }
 catch (Exception e) { throw new IllegalStateException("Invalid stored booking JSON", e); }
}

private String required(JsonNode node, String key, int max) {
 String value = optional(node, key, max);
 if (value.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing " + key);
 return value;
}

private String optional(JsonNode node, String key, int max) {
 String value = node.path(key).asText("").trim();
 if (value.length() > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + key);
 return value;
}
}