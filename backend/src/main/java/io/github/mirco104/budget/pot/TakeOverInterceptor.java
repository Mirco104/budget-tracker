package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.user.AppUserDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * R97, decision 181: the take-over runs before any request of a signed-in user reads or writes. A tab that was open
 * during the update may start with a change, and the difference to the remembered stand would contain it for good.
 */
@Configuration
public class TakeOverInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    // Looked up late: the web configuration is built before the services
    private final ObjectProvider<DueEntries> dueEntries;

    public TakeOverInterceptor(ObjectProvider<DueEntries> dueEntries) {
        this.dueEntries = dueEntries;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AppUserDetails) {
            dueEntries.getObject().takeOver();
        }
        return true;
    }
}
