package com.careerflow.service;

import com.careerflow.dto.AuthRequest;
import com.careerflow.dto.AuthResponse;
import com.careerflow.entity.UserAccount;
import com.careerflow.entity.UserCVDraft;
import com.careerflow.entity.UserScanRecord;
import com.careerflow.repository.UserAccountRepository;
import com.careerflow.repository.UserCVDraftRepository;
import com.careerflow.repository.UserScanRecordRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {

    private final UserAccountRepository userAccountRepository;
    private final UserScanRecordRepository scanRecordRepository;
    private final UserCVDraftRepository cvDraftRepository;

    // Token -> UserAccount mapping (thread-safe session token store)
    private final Map<String, Long> sessionTokens = new ConcurrentHashMap<>();

    // BCrypt keeps its own per-password salt inside the hash string.
    // The legacy `salt` column is kept (non-null) and set to this marker for BCrypt users.
    static final String BCRYPT_MARKER = "bcrypt";
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthService(UserAccountRepository userAccountRepository,
                       UserScanRecordRepository scanRecordRepository,
                       UserCVDraftRepository cvDraftRepository) {
        this.userAccountRepository = userAccountRepository;
        this.scanRecordRepository = scanRecordRepository;
        this.cvDraftRepository = cvDraftRepository;
    }

    @PostConstruct
    public void seedDemoUser() {
        if (!userAccountRepository.existsByEmail("demo@careerflow.dev")) {
            String hash = passwordEncoder.encode("demo123");
            UserAccount demoUser = new UserAccount("demo@careerflow.dev", hash, BCRYPT_MARKER, "Sithum Manusha");
            userAccountRepository.save(demoUser);
        }
    }

    public AuthResponse register(AuthRequest request) {
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (request.getPassword() == null || request.getPassword().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters");
        }
        if (userAccountRepository.existsByEmail(request.getEmail().toLowerCase().trim())) {
            throw new IllegalArgumentException("Email is already registered");
        }

        String hash = passwordEncoder.encode(request.getPassword());
        String name = request.getFullName() != null && !request.getFullName().isBlank() 
                ? request.getFullName().trim() : "Software Engineer Candidate";

        UserAccount user = new UserAccount(request.getEmail().toLowerCase().trim(), hash, BCRYPT_MARKER, name);
        user = userAccountRepository.save(user);

        String token = issueToken(user.getId());
        return new AuthResponse(user.getId(), user.getEmail(), user.getFullName(), token, "Registration successful");
    }

    public AuthResponse login(AuthRequest request) {
        if (request.getEmail() == null || request.getPassword() == null) {
            throw new IllegalArgumentException("Email and password are required");
        }

        Optional<UserAccount> userOpt = userAccountRepository.findByEmail(request.getEmail().toLowerCase().trim());
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("Invalid email or password");
        }

        UserAccount user = userOpt.get();
        if (!passwordMatches(request.getPassword(), user)) {
            throw new IllegalArgumentException("Invalid email or password");
        }

        // Transparently upgrade accounts created with the old SHA-256 scheme
        if (!isBcrypt(user)) {
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
            user.setSalt(BCRYPT_MARKER);
            userAccountRepository.save(user);
        }

        String token = issueToken(user.getId());
        return new AuthResponse(user.getId(), user.getEmail(), user.getFullName(), token, "Login successful");
    }

    public UserAccount validateTokenAndGetUser(String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring(7).trim();
        Long userId = sessionTokens.get(token);
        if (userId == null) {
            return null;
        }
        return userAccountRepository.findById(userId).orElse(null);
    }

    private String issueToken(Long userId) {
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(
                (userId + ":" + System.currentTimeMillis() + ":" + generateSalt()).getBytes(StandardCharsets.UTF_8)
        );
        sessionTokens.put(token, userId);
        return token;
    }

    private String generateSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt);
    }

    private boolean isBcrypt(UserAccount user) {
        String hash = user.getPasswordHash();
        return BCRYPT_MARKER.equals(user.getSalt()) || (hash != null && hash.startsWith("$2"));
    }

    private boolean passwordMatches(String rawPassword, UserAccount user) {
        if (isBcrypt(user)) {
            return passwordEncoder.matches(rawPassword, user.getPasswordHash());
        }
        String legacy = hashPassword(rawPassword, user.getSalt());
        return MessageDigest.isEqual(
                legacy.getBytes(StandardCharsets.UTF_8),
                user.getPasswordHash().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Legacy salted SHA-256 hash. Only used to verify (and then upgrade)
     * accounts created before the switch to BCrypt.
     */
    public String hashPassword(String password, String salt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (Exception e) {
            throw new RuntimeException("Error hashing password", e);
        }
    }
}
