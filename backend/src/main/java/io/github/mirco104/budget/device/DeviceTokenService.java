package io.github.mirco104.budget.device;

import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.user.AppUserDetails;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stay signed in on this device (US45, decision 102): issues the token of a device, turns it into a new session when
 * there is none, and signs devices out. A session remembers its token and when it signed in, so a sign-out ends running
 * sessions at once ({@link DeviceSessionFilter}).
 */
@Service
public class DeviceTokenService {

    /** The id of the device token a session belongs to; missing for a session without "stay signed in". */
    public static final String SESSION_TOKEN = DeviceTokenService.class.getName() + ".TOKEN";
    /** When the session signed in, compared with {@code users.signed_out_before}. */
    public static final String SESSION_SIGNED_IN_AT = DeviceTokenService.class.getName() + ".SIGNED_IN_AT";

    // Only identifies the tokens this app made; the token is never checked by a provider
    static final String AUTHENTICATION_KEY = "budget-device-token";

    private final DeviceTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final boolean secureCookie;
    private final String cookieName;
    private final SecureRandom random = new SecureRandom();

    public DeviceTokenService(
            DeviceTokenRepository tokenRepository, UserRepository userRepository, CurrentUser currentUser,
            Clock clock, @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.currentUser = currentUser;
        this.clock = clock;
        this.secureCookie = secureCookie;
        // The __Host- prefix needs Secure, so plain HTTP (local, home network) uses the name without it
        this.cookieName = secureCookie ? "__Host-remember" : "remember";
    }

    /** Marks a new session as signed in now; every sign-in calls this after the new session id. */
    public void markSignedIn(HttpServletRequest request) {
        request.getSession(true).setAttribute(SESSION_SIGNED_IN_AT, Instant.now(clock));
    }

    /** After a sign-in with the box ticked: a new token for this device and its cookie. */
    @Transactional
    public void issue(User user, HttpServletRequest request, HttpServletResponse response) {
        Instant now = Instant.now(clock);
        tokenRepository.deleteExpired(now.minus(DeviceToken.IDLE), now.minus(DeviceToken.MAX_AGE));
        RememberToken token = RememberToken.generate(random);
        DeviceToken device = tokenRepository.save(new DeviceToken(userRepository.getReferenceById(user.getId()),
                token.selector(), RememberToken.hash(token.validator()),
                DeviceLabel.of(request.getHeader(HttpHeaders.USER_AGENT)), now));
        request.getSession(true).setAttribute(SESSION_TOKEN, device.getId());
        writeCookie(response, token.cookieValue(), device.expiresAt(), now);
    }

    /**
     * Without a session: the user of the device token in the cookie, or null. Rotates the validator; a validator that
     * was replaced more than a minute ago counts as copied and deletes the token (decision 102 (4)).
     */
    @Transactional
    public Authentication autoLogin(HttpServletRequest request, HttpServletResponse response) {
        String value = cookieValue(request);
        if (value == null) {
            return null;
        }
        Optional<RememberToken> parsed = RememberToken.parse(value);
        Optional<DeviceToken> found = parsed.flatMap(token -> tokenRepository.findBySelector(token.selector()));
        if (found.isEmpty()) {
            clearCookie(response);
            return null;
        }
        DeviceToken device = found.get();
        Instant now = Instant.now(clock);
        if (device.isExpired(now)) {
            tokenRepository.delete(device);
            clearCookie(response);
            return null;
        }
        DeviceToken.Check check = device.check(parsed.get().validator(), now);
        if (check == DeviceToken.Check.WRONG) {
            tokenRepository.delete(device);
            clearCookie(response);
            return null;
        }
        if (check == DeviceToken.Check.CURRENT) {
            RememberToken next = RememberToken.generate(random);
            RememberToken rotated = new RememberToken(parsed.get().selector(), next.validator());
            device.rotate(RememberToken.hash(rotated.validator()), now);
            writeCookie(response, rotated.cookieValue(), device.expiresAt(), now);
        }
        // PREVIOUS: a parallel call of the same page load; the cookie of the first one stays
        User user = userRepository.findById(device.getOwner().getId()).orElseThrow();
        user.recordLogin(now);
        // A new session id against session fixation, like every sign-in
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute(SESSION_TOKEN, device.getId());
        session.setAttribute(SESSION_SIGNED_IN_AT, now);
        AppUserDetails details = AppUserDetails.from(user);
        return new RememberMeAuthenticationToken(AUTHENTICATION_KEY, details, details.getAuthorities());
    }

    /**
     * Decision 102 (6): a session ends when its device was signed out or expired, or when it signed in before
     * {@code users.signed_out_before}.
     */
    @Transactional(readOnly = true)
    public boolean isSessionValid(Long userId, Long tokenId, Instant signedInAt) {
        Optional<User> user = userRepository.findById(userId);
        if (user.isEmpty()) {
            return false;
        }
        Instant signedOutBefore = user.get().getSignedOutBefore();
        if (signedOutBefore != null && (signedInAt == null || signedInAt.isBefore(signedOutBefore))) {
            return false;
        }
        if (tokenId == null) {
            return true;
        }
        Instant now = Instant.now(clock);
        return tokenRepository.findById(tokenId).filter(device -> !device.isExpired(now)).isPresent();
    }

    /** Sign out on this device: deletes its token and the cookie. */
    @Transactional
    public void forget(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(SESSION_TOKEN) instanceof Long id) {
            tokenRepository.deleteById(id);
        }
        RememberToken.parse(cookieValue(request))
                .flatMap(token -> tokenRepository.findBySelector(token.selector()))
                .ifPresent(tokenRepository::delete);
        if (cookieValue(request) != null) {
            clearCookie(response);
        }
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> list(HttpSession session) {
        Long current = currentToken(session);
        Instant now = Instant.now(clock);
        return tokenRepository.findByOwnerOrderByLastUsedAtDescIdDesc(currentUser.get()).stream()
                .filter(device -> !device.isExpired(now))
                .map(device -> DeviceResponse.from(device, device.getId().equals(current)))
                .toList();
    }

    /** 404 for another user's device (R15). Its session ends with the next call. */
    @Transactional
    public void revoke(Long id) {
        DeviceToken device = tokenRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Gerät " + id + " nicht gefunden."));
        tokenRepository.delete(device);
    }

    /** Every other device and session of the user ends; this one stays (sign out everywhere else, password change). */
    @Transactional
    public void signOutOthers(User user, HttpSession session) {
        Instant now = Instant.now(clock);
        Long current = currentToken(session);
        if (current == null) {
            tokenRepository.deleteByOwner(user);
        } else {
            tokenRepository.deleteByOwnerExcept(user, current);
        }
        userRepository.findById(user.getId()).orElseThrow().signOutBefore(now);
        if (session != null) {
            session.setAttribute(SESSION_SIGNED_IN_AT, now);
        }
    }

    /** US36: a new password from a link ends every device and session of the account. */
    @Transactional
    public void signOutEverywhere(User user) {
        tokenRepository.deleteByOwner(user);
        userRepository.findById(user.getId()).orElseThrow().signOutBefore(Instant.now(clock));
    }

    private static Long currentToken(HttpSession session) {
        return session != null && session.getAttribute(SESSION_TOKEN) instanceof Long id ? id : null;
    }

    private String cookieValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(cookieName)) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void writeCookie(HttpServletResponse response, String value, Instant expiresAt, Instant now) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(value, Duration.between(now, expiresAt)).toString());
    }

    private void clearCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    // Decision 102 (3): HttpOnly, SameSite=Strict, Path=/ and no domain, as the __Host- prefix demands
    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(cookieName, value)
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
