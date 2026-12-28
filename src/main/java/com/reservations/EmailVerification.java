package com.reservations;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpSession;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/email-verification")
public class EmailVerification {
    private static final int MAX_SENDS = 5;
    private static final int MAX_GUESSES = 5;
    private static final Duration RESEND_DELAY = Duration.ofSeconds(150);
    private static final Duration CODE_LIFETIME = Duration.ofMinutes(2);
    private static final Duration SEND_RESET = Duration.ofMinutes(15);
    private static final String SESSION_OWNER = "emailVerificationOwner";
    private static final String SIGN_UP = "email_challenges";
    private static final String RESET = "password_reset_challenges";
    private final SecureRandom random = new SecureRandom();

    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String from;

    EmailVerification(JdbcTemplate db, PasswordEncoder passwords, ObjectProvider<JavaMailSender> mailSender,
            @Value("${APP_MAIL_FROM:}") String from) {
        this.db = db;
        this.passwords = passwords;
        this.mailSender = mailSender;
        this.from = from;
    }

    public record EmailRequest(String email) {}
    public record VerifyRequest(String email, String code) {}
    public record ResetRequest(String email, String password, String confirmPassword) {}

    private record Challenge(String owner, String hash, Instant sent, int sends, int guesses, boolean verified) {}

    @Transactional
    @PostMapping("/send")
    public Map<String, Long> send(@RequestBody EmailRequest request, HttpSession session) {
        return sendCode(normalizeEmail(request.email()), session, SIGN_UP);
    }

    @Transactional
    @PostMapping("/reset/send")
    public Map<String, Long> sendReset(@RequestBody EmailRequest request, HttpSession session) {
        return sendCode(normalizeEmail(request.email()), session, RESET);
    }

    private Map<String, Long> sendCode(String email, HttpSession session, String table) {
        boolean reset = RESET.equals(table);
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || from.isBlank()) {
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "Email delivery is not configured.");
        }
        db.update("""
            INSERT INTO %1$s (email) VALUES (?)
            ON DUPLICATE KEY UPDATE email = %1$s.email
            """.formatted(table), email);
        Challenge current = lock(email, table);
        Instant now = Instant.now();
        int sends = 0;
        if (current.sent() != null && now.isBefore(current.sent().plus(SEND_RESET))) {
            sends = current.sends();
            Duration delay = sends >= MAX_SENDS ? SEND_RESET : RESEND_DELAY;
            Instant nextSend = current.sent().plus(delay);
            if (now.isBefore(nextSend)) {
                long remaining = Math.max(1, Duration.between(now, nextSend).toSeconds() + 1);
                ResponseStatusException limited = failure(HttpStatus.TOO_MANY_REQUESTS,
                    "You can request another code in " + remaining + " seconds.");
                limited.getBody().setProperty("retryAfterSeconds", remaining);
                throw limited;
            }
        }
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String hash = passwords.encode(code);
        boolean canSend = !reset || Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM accounts WHERE email = ?)", Boolean.class, email));
        if (canSend) {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject(reset ? "Your makeMyBooking password reset code" : "Your reservation account verification code");
            message.setText("Your verification code is " + code + ". It expires in 2 minutes.");
            try {
                sender.send(message);
            } catch (MailException deliveryFailed) {
                if (!reset) throw failure(HttpStatus.SERVICE_UNAVAILABLE, "Could not send the code. Try again later.");
                LoggerFactory.getLogger(EmailVerification.class).warn("Password reset email delivery failed.");
                canSend = false;
            }
        }
        db.update("""
            UPDATE %s SET owner_token = ?, code_hash = ?, last_sent = ?, send_count = ?,
                failed_attempts = 0, verified = FALSE WHERE email = ?
            """.formatted(table), owner(session), canSend ? hash : null, Timestamp.from(Instant.now()), sends + 1, email);
        return Map.of("resendSeconds", (sends + 1 == MAX_SENDS ? SEND_RESET : RESEND_DELAY).toSeconds(),
            "expiresInSeconds", CODE_LIFETIME.toSeconds());
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    @PostMapping("/verify")
    public void verify(@RequestBody VerifyRequest request, HttpSession session) {
        verifyCode(request, session, SIGN_UP);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    @PostMapping("/reset/verify")
    public void verifyReset(@RequestBody VerifyRequest request, HttpSession session) {
        verifyCode(request, session, RESET);
    }

    private void verifyCode(VerifyRequest request, HttpSession session, String table) {
        String email = normalizeEmail(request.email());
        Challenge current = lock(email, table);
        if (current == null || !owner(session).equals(current.owner()) || current.sent() == null
                || !Instant.now().isBefore(current.sent().plus(CODE_LIFETIME))) {
            throw failure(HttpStatus.BAD_REQUEST, "The code expired or is unavailable. Request a new code.");
        }
        if (current.verified()) return;
        if (current.guesses() >= MAX_GUESSES) {
            throw failure(HttpStatus.TOO_MANY_REQUESTS, "Too many incorrect codes. Request a new code.");
        }
        if (current.hash() == null || request.code() == null || !request.code().matches("[0-9]{6}")
                || !passwords.matches(request.code(), current.hash())) {
            int guesses = current.guesses() + 1;
            db.update("UPDATE %s SET failed_attempts = ? WHERE email = ?".formatted(table), guesses, email);
            throw failure(HttpStatus.BAD_REQUEST, guesses == MAX_GUESSES
                ? "Too many incorrect codes. Request a new code." : "Incorrect code. Check the email and try again.");
        }
        db.update("UPDATE %s SET verified = TRUE, code_hash = NULL WHERE email = ?".formatted(table), email);
    }

    void consume(String email, HttpSession session) {
        consume(email, session, SIGN_UP);
    }

    @Transactional
    @PostMapping("/reset/password")
    public void resetPassword(@RequestBody ResetRequest request, HttpSession session) {
        String email = normalizeEmail(request.email());
        AccountPasswords.validate(request.password(), request.confirmPassword());
        consume(email, session, RESET);
        int changed = db.update("UPDATE accounts SET password_hash = ? WHERE email = ?",
            passwords.encode(request.password()), email);
        if (changed == 0) throw failure(HttpStatus.BAD_REQUEST, "Could not reset the password. Request a new code.");
    }

    private void consume(String email, HttpSession session, String table) {
        Challenge current = lock(email, table);
        if (current == null || !owner(session).equals(current.owner()) || !current.verified()
                || !Instant.now().isBefore(current.sent().plus(SEND_RESET))) {
            ResponseStatusException invalid = failure(HttpStatus.BAD_REQUEST, "Verify your email again to continue.");
            invalid.getBody().setProperty("verificationRequired", true);
            throw invalid;
        }
        db.update("UPDATE %s SET verified = FALSE, owner_token = NULL WHERE email = ?".formatted(table), email);
    }

    private Challenge lock(String email, String table) {
        return db.query("""
            SELECT owner_token, code_hash, last_sent, send_count, failed_attempts, verified
            FROM %s WHERE email = ? FOR UPDATE
            """.formatted(table), (row, index) -> {
                Timestamp sent = row.getTimestamp("last_sent");
                return new Challenge(row.getString("owner_token"), row.getString("code_hash"),
                    sent == null ? null : sent.toInstant(), row.getInt("send_count"),
                    row.getInt("failed_attempts"), row.getBoolean("verified"));
            }, email).stream().findFirst().orElse(null);
    }

    private static String owner(HttpSession session) {
        synchronized (session) {
            String token = (String) session.getAttribute(SESSION_OWNER);
            if (token == null) {
                token = UUID.randomUUID().toString();
                session.setAttribute(SESSION_OWNER, token);
            }
            return token;
        }
    }

    static String normalizeEmail(String value) {
        String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw failure(HttpStatus.BAD_REQUEST, "Enter a valid email address.");
        }
        return email;
    }

    private static ResponseStatusException failure(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
