package io.github.mirco104.budget.auth;

import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.device.DeviceTokenService;
import io.github.mirco104.budget.user.AppUserDetails;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sign-in and sign-out with a session cookie (US14). */
@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final LoginAttempts loginAttempts;
    private final CurrentUser currentUser;
    private final UserRepository userRepository;
    private final Clock clock;
    private final DeviceTokenService deviceTokenService;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public AuthService(
            AuthenticationManager authenticationManager, LoginAttempts loginAttempts, CurrentUser currentUser,
            UserRepository userRepository, Clock clock, DeviceTokenService deviceTokenService) {
        this.authenticationManager = authenticationManager;
        this.loginAttempts = loginAttempts;
        this.currentUser = currentUser;
        this.userRepository = userRepository;
        this.clock = clock;
        this.deviceTokenService = deviceTokenService;
    }

    /** 401 for wrong e-mail or password (same text), 429 while the e-mail is locked, even with the right password. */
    @Transactional
    public void login(LoginRequest login, HttpServletRequest request, HttpServletResponse response) {
        String email = login.email().trim().toLowerCase(Locale.ROOT);
        // Client IP from the reverse proxy in production (forward-headers-strategy=native), the direct peer in dev
        String ip = request.getRemoteAddr();
        if (loginAttempts.isLocked(email) || loginAttempts.isLockedByIp(ip)) {
            throw new LoginLockedException();
        }
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(email, login.password()));
        } catch (AuthenticationException e) {
            loginAttempts.recordFailure(email);
            loginAttempts.recordIpFailure(ip);
            throw new InvalidCredentialsException();
        }
        loginAttempts.reset(email);
        loginAttempts.resetIp(ip);
        Long userId = ((AppUserDetails) authentication.getPrincipal()).id();
        recordLogin(userId);
        signIn(authentication, Boolean.TRUE.equals(login.remember()), request, response);
    }

    /**
     * US45: confirms a session from a device token with the password. 400 on password if it is wrong (counts for the
     * lock of e-mail and IP, US14), 429 while locked.
     */
    @Transactional
    public void confirm(String password, HttpServletRequest request, HttpServletResponse response) {
        User user = userRepository.findById(currentUser.details().id()).orElseThrow();
        String email = user.getEmail();
        String ip = request.getRemoteAddr();
        if (loginAttempts.isLocked(email) || loginAttempts.isLockedByIp(ip)) {
            throw new LoginLockedException();
        }
        try {
            authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, password));
        } catch (AuthenticationException e) {
            loginAttempts.recordFailure(email);
            loginAttempts.recordIpFailure(ip);
            throw new InvalidFieldException("password", "Das Passwort ist falsch.");
        }
        loginAttempts.reset(email);
        loginAttempts.resetIp(ip);
        confirmed(user, request, response);
    }

    /**
     * The session counts as fully signed in from now on (US45). Keeps the device token and the sign-in time of the
     * session; a new session id because the rights grow.
     */
    public void confirmed(User user, HttpServletRequest request, HttpServletResponse response) {
        request.changeSessionId();
        AppUserDetails details = AppUserDetails.from(user);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities()));
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }

    public void logout(HttpServletRequest request, HttpServletResponse response) {
        deviceTokenService.forget(request, response);
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    @Transactional(readOnly = true)
    public MeResponse me() {
        return MeResponse.from(userRepository.findById(currentUser.details().id()).orElseThrow());
    }

    /** Signs in a user who just set their password, e.g. after accepting an invitation (US15). */
    @Transactional
    public void signIn(User user, HttpServletRequest request, HttpServletResponse response) {
        signIn(user, false, request, response);
    }

    /** Like {@link #signIn(User, HttpServletRequest, HttpServletResponse)}, with a device token if asked (US45). */
    @Transactional
    public void signIn(User user, boolean remember, HttpServletRequest request, HttpServletResponse response) {
        recordLogin(user.getId());
        AppUserDetails details = AppUserDetails.from(user);
        signIn(UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities()),
                remember, request, response);
    }

    // For the user overview (US25)
    private void recordLogin(Long userId) {
        userRepository.findById(userId).ifPresent(user -> user.recordLogin(Instant.now(clock)));
    }

    // A new session id on every sign-in against session fixation
    private void signIn(
            Authentication authentication, boolean remember, HttpServletRequest request, HttpServletResponse response) {
        // A sign-in replaces the token this device may have had (US45)
        deviceTokenService.forget(request, response);
        request.getSession(true);
        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        deviceTokenService.markSignedIn(request);
        if (remember) {
            Long userId = ((AppUserDetails) authentication.getPrincipal()).id();
            deviceTokenService.issue(userRepository.findById(userId).orElseThrow(), request, response);
        }
    }
}
