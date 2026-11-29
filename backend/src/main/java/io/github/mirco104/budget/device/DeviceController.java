package io.github.mirco104.budget.device;

import io.github.mirco104.budget.user.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** US45: the devices that stay signed in, under Einstellungen > Konto. */
@RestController
@RequestMapping("/api/account/devices")
public class DeviceController {

    private final DeviceTokenService deviceTokenService;
    private final CurrentUser currentUser;

    public DeviceController(DeviceTokenService deviceTokenService, CurrentUser currentUser) {
        this.deviceTokenService = deviceTokenService;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<DeviceResponse> list(HttpServletRequest request) {
        return deviceTokenService.list(request.getSession(false));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long id) {
        deviceTokenService.revoke(id);
    }

    @PostMapping("/sign-out-others")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void signOutOthers(HttpServletRequest request) {
        deviceTokenService.signOutOthers(currentUser.get(), request.getSession(false));
    }
}
