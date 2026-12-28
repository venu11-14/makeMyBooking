package com.reservations;

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import jakarta.servlet.http.HttpSession;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class BookingController {
    private static final Pattern PASSWORD_LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern PASSWORD_DIGIT = Pattern.compile("[0-9]");
    private static final Pattern PASSWORD_SPECIAL = Pattern.compile("\\p{Punct}");

    private static final String AVAILABLE = """
        NOT EXISTS (SELECT 1 FROM bookings b WHERE b.room_id = r.id
          AND b.cancelled = FALSE AND b.check_in < ? AND b.check_out > ?)
        """;
    private static final String BOOKING_DETAILS = """
        SELECT b.id, h.name AS hotel, r.name AS room, b.check_in, b.check_out,
               b.guests, b.total, b.cancelled
        FROM bookings b JOIN rooms r ON r.id = b.room_id
        JOIN hotels h ON h.id = r.hotel_id
        """;

    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final EmailVerification emailVerification;

    BookingController(JdbcTemplate db, PasswordEncoder passwords, EmailVerification emailVerification) {
        this.db = db;
        this.passwords = passwords;
        this.emailVerification = emailVerification;
    }

    public record Registration(String firstName, String lastName, String countryCode, String mobile,
            String email, String gender, String password, String confirmPassword, String role) {}
    public record Hotel(String name, String city, String address, String description, String photoUrl) {}
    public record Room(String name, int capacity, BigDecimal rate) {}
    public record Stay(long roomId, LocalDate checkIn, LocalDate checkOut, int guests) {}

    @GetMapping("/session")
    Map<String, String> session(Principal user, CsrfToken csrf) {
        String token = csrf.getToken();
        if (user == null) return Map.of("email", "", "role", "", "fullName", "", "csrf", token);
        return db.queryForObject("""
            SELECT a.role, COALESCE(CONCAT(p.first_name, ' ', p.last_name), '') AS full_name
            FROM accounts a LEFT JOIN account_profiles p ON p.account_id = a.id
            WHERE a.email = ?
            """, (row, index) -> Map.of("email", user.getName(), "role", row.getString("role"),
                "fullName", row.getString("full_name"), "csrf", token), user.getName());
    }

    @Transactional
    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public void register(@RequestBody Registration account, HttpSession session) {
        String email = EmailVerification.normalizeEmail(account.email());
        String firstName = required(account.firstName(), 80);
        String lastName = required(account.lastName(), 80);
        String mobile = registrationMobile(account.countryCode(), account.mobile());
        if (account.gender() == null || !Set.of("WOMAN", "MAN", "NON_BINARY", "OTHER", "UNDISCLOSED").contains(account.gender())) {
            throw badRequest("Select a gender option.");
        }
        if (account.role() == null || !Set.of("GUEST", "BUSINESS").contains(account.role())) {
            throw badRequest("Select Personal Account or Business Account.");
        }
        if (account.password() == null || account.password().length() < 8 || account.password().length() > 20
                || !PASSWORD_LETTER.matcher(account.password()).find()
                || !PASSWORD_DIGIT.matcher(account.password()).find()
                || !PASSWORD_SPECIAL.matcher(account.password()).find()) {
            throw badRequest("Use 8–20 characters with at least one letter, one digit, and one special character.");
        }
        if (!account.password().equals(account.confirmPassword())) {
            throw badRequest("The passwords do not match.");
        }
        emailVerification.consume(email, session);
        try {
            db.update("INSERT INTO accounts (email, password_hash, role) VALUES (?, ?, ?)",
                email, passwords.encode(account.password()), account.role());
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That email is already registered.");
        }
        db.update("""
            INSERT INTO account_profiles (account_id, first_name, last_name, mobile_number, gender)
            SELECT id, ?, ?, ?, ? FROM accounts WHERE email = ?
            """, firstName, lastName, mobile, account.gender(), email);
    }

    private static String registrationMobile(String countryCode, String mobile) {
        if (countryCode == null || !Set.of("+91", "+1", "+44", "+61", "+971").contains(countryCode)) {
            throw badRequest("Select a supported country code.");
        }
        String digits = required(mobile, 25).replaceAll("[ ()-]", "");
        String pattern = "+91".equals(countryCode) ? "[0-9]{10}" : "[0-9]{6,13}";
        String number = countryCode + digits;
        if (!digits.matches(pattern) || number.length() > 16) {
            throw badRequest("Enter a valid mobile number for the selected country. Indian numbers need 10 digits.");
        }
        return number;
    }

    @GetMapping("/hotels")
    List<Map<String, Object>> hotels(@RequestParam String city, @RequestParam LocalDate checkIn,
            @RequestParam LocalDate checkOut, @RequestParam int guests) {
        validateStay(checkIn, checkOut, guests);
        return db.queryForList("""
            SELECT h.id, h.name, h.city, h.address, h.description, h.photo_url,
                   MIN(r.nightly_rate) AS from_rate
            FROM hotels h LEFT JOIN rooms r ON r.hotel_id = h.id AND r.capacity >= ? AND
            """ + AVAILABLE + """
            WHERE h.city = ?
            GROUP BY h.id, h.name, h.city, h.address, h.description, h.photo_url
            ORDER BY h.name
            """, guests, checkOut, checkIn, required(city, 100));
    }

    @GetMapping("/hotels/{id}/rooms")
    List<Map<String, Object>> rooms(@PathVariable long id, @RequestParam LocalDate checkIn,
            @RequestParam LocalDate checkOut, @RequestParam int guests) {
        validateStay(checkIn, checkOut, guests);
        return db.queryForList("""
            SELECT r.id, r.name, r.capacity, r.nightly_rate, r.nightly_rate * ? AS total
            FROM rooms r WHERE r.hotel_id = ? AND r.capacity >= ? AND
            """ + AVAILABLE + " ORDER BY r.nightly_rate, r.id",
            ChronoUnit.DAYS.between(checkIn, checkOut), id, guests, checkOut, checkIn);
    }

    @GetMapping("/business/hotels")
    List<Map<String, Object>> ownedHotels(Principal user) {
        return db.queryForList("SELECT id, name, city FROM hotels WHERE owner_id = ? ORDER BY name", accountId(user));
    }

    @PostMapping("/business/hotels")
    @ResponseStatus(HttpStatus.CREATED)
    void createHotel(Principal user, @RequestBody Hotel hotel) {
        db.update("INSERT INTO hotels (owner_id, name, city, address, description, photo_url) VALUES (?, ?, ?, ?, ?, ?)",
            accountId(user), required(hotel.name(), 150), required(hotel.city(), 100),
            required(hotel.address(), 255), required(hotel.description(), 2000), photo(hotel.photoUrl()));
    }

    @PostMapping("/business/hotels/{id}/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    void createRoom(Principal user, @PathVariable long id, @RequestBody Room room) {
        if (room.capacity() < 1 || room.rate() == null || room.rate().signum() <= 0
                || room.rate().scale() > 2 || room.rate().compareTo(new BigDecimal("99999999.99")) > 0) {
            throw badRequest("Enter a positive capacity and a nightly rate with up to two decimal places.");
        }
        int count = db.update("""
            INSERT INTO rooms (hotel_id, name, capacity, nightly_rate)
            SELECT id, ?, ?, ? FROM hotels WHERE id = ? AND owner_id = ?
            """, required(room.name(), 150), room.capacity(), room.rate(), id, accountId(user));
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Hotel not found.");
    }

    @GetMapping("/business/bookings")
    List<Map<String, Object>> businessBookings(Principal user) {
        return db.queryForList(BOOKING_DETAILS.replace("SELECT b.id", "SELECT a.email AS guest, b.id")
            + "JOIN accounts a ON a.id = b.guest_id WHERE h.owner_id = ? ORDER BY b.id DESC", accountId(user));
    }

    @GetMapping("/bookings")
    List<Map<String, Object>> personalBookings(Principal user) {
        return db.queryForList(BOOKING_DETAILS + "WHERE b.guest_id = ? ORDER BY b.id DESC", accountId(user));
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public void book(Principal user, @RequestBody Stay stay) {
        validateStay(stay.checkIn(), stay.checkOut(), stay.guests());
        List<BigDecimal> rates = db.query("""
            SELECT nightly_rate FROM rooms WHERE id = ? AND capacity >= ? FOR UPDATE
            """, (row, index) -> row.getBigDecimal(1), stay.roomId(), stay.guests());
        if (rates.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Suitable room not found.");
        boolean available = Boolean.TRUE.equals(db.queryForObject(
            "SELECT " + AVAILABLE + " FROM rooms r WHERE r.id = ?", Boolean.class,
            stay.checkOut(), stay.checkIn(), stay.roomId()));
        if (!available) throw new ResponseStatusException(HttpStatus.CONFLICT, "The room is no longer available.");
        BigDecimal total = rates.get(0).multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(stay.checkIn(), stay.checkOut())));
        db.update("""
            INSERT INTO bookings (room_id, guest_id, guests, check_in, check_out, total)
            VALUES (?, ?, ?, ?, ?, ?)
            """, stay.roomId(), accountId(user), stay.guests(), stay.checkIn(), stay.checkOut(), total);
    }

    @PostMapping("/bookings/{id}/cancel")
    void cancel(Principal user, @PathVariable long id) {
        int count = db.update("UPDATE bookings SET cancelled = TRUE WHERE id = ? AND guest_id = ? AND check_in > ?",
            id, accountId(user), today());
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No cancellable booking found.");
    }

    private long accountId(Principal user) {
        return db.queryForObject("SELECT id FROM accounts WHERE email = ?", Long.class, user.getName());
    }

    private static LocalDate today() {
        return LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
    }

    private static void validateStay(LocalDate arrival, LocalDate departure, int guests) {
        if (arrival == null || departure == null || arrival.isBefore(today()) || !departure.isAfter(arrival)
                || ChronoUnit.DAYS.between(arrival, departure) > 30 || departure.getYear() > 9999 || guests < 1) {
            throw badRequest("Choose valid dates for a stay of 1–30 nights and at least one guest.");
        }
    }

    private static String required(String value, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw badRequest("A required field is empty or too long.");
        }
        return value.trim();
    }

    private static String photo(String value) {
        if (value == null || value.isBlank()) return null;
        String url = required(value, 1000);
        try {
            URI uri = URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return url;
            }
        } catch (IllegalArgumentException invalidUrl) {
            throw badRequest("Enter a valid HTTPS photo URL.");
        }
        throw badRequest("Enter a valid HTTPS photo URL.");
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
