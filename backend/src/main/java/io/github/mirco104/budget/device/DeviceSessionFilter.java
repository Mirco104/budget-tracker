package io.github.mirco104.budget.device;

import io.github.mirco104.budget.user.AppUserDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Decision 102 (6): on every request, ends a session whose device was signed out (or that signed in before
 * {@code users.signed_out_before}); without a session, signs in with the device token in the cookie. Not a bean, so
 * it runs only inside the security chain (SecurityConfig), not a second time as a servlet filter.
 */
public class DeviceSessionFilter extends OncePerRequestFilter {

    private final DeviceTokenService deviceTokenService;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public DeviceSessionFilter(DeviceTokenService deviceTokenService) {
        this.deviceTokenService = deviceTokenService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        HttpSession session = request.getSession(false);
        if (session != null && authentication != null
                && authentication.getPrincipal() instanceof AppUserDetails details
                && !deviceTokenService.isSessionValid(details.id(),
                        session.getAttribute(DeviceTokenService.SESSION_TOKEN) instanceof Long id ? id : null,
                        session.getAttribute(DeviceTokenService.SESSION_SIGNED_IN_AT) instanceof Instant at
                                ? at : null)) {
            session.invalidate();
            SecurityContextHolder.clearContext();
            authentication = null;
        }
        if (authentication == null) {
            Authentication remembered = deviceTokenService.autoLogin(request, response);
            if (remembered != null) {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(remembered);
                SecurityContextHolder.setContext(context);
                securityContextRepository.saveContext(context, request, response);
            }
        }
        chain.doFilter(request, response);
    }
}
