package io.github.mirco104.budget.account;

import io.github.mirco104.budget.auth.AuthService;
import io.github.mirco104.budget.auth.MeResponse;
import io.github.mirco104.budget.plan.DueEntries;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** US16: the signed-in user's own account. */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService accountService;
    private final AccountExportService exportService;
    private final AuthService authService;
    private final DueEntries dueEntries;

    public AccountController(AccountService accountService, AccountExportService exportService,
            AuthService authService, DueEntries dueEntries) {
        this.exportService = exportService;
        this.dueEntries = dueEntries;
        this.accountService = accountService;
        this.authService = authService;
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request, HttpServletRequest http) {
        accountService.changePassword(request, http.getSession(false));
    }

    @PutMapping("/display-name")
    public MeResponse changeDisplayName(@Valid @RequestBody ChangeDisplayNameRequest request) {
        return MeResponse.from(accountService.changeDisplayName(request));
    }

    @PutMapping("/stage")
    public MeResponse changeStage(@Valid @RequestBody ChangeStageRequest request) {
        return MeResponse.from(accountService.changeStage(request));
    }

    @PutMapping("/setup")
    public MeResponse changeSetup(@Valid @RequestBody ChangeSetupRequest request) {
        return MeResponse.from(accountService.changeSetup(request));
    }

    @PutMapping("/wealth-level")
    public MeResponse changeWealthLevel(@Valid @RequestBody ChangeWealthLevelRequest request) {
        return MeResponse.from(accountService.changeWealthLevel(request));
    }

    @PutMapping("/wealth-setup")
    public MeResponse changeWealthSetup(@Valid @RequestBody ChangeSetupRequest request) {
        return MeResponse.from(accountService.changeWealthSetup(request));
    }

    @PutMapping("/email")
    public MeResponse changeEmail(@Valid @RequestBody ChangeEmailRequest request) {
        return MeResponse.from(accountService.changeEmail(request));
    }

    @GetMapping("/export")
    public ResponseEntity<AccountExport> export() {
        dueEntries.enter();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"budget-export.json\"")
                .body(exportService.export());
    }

    /** Deletes the account with all data and ends the session. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @Valid @RequestBody DeleteAccountRequest delete, HttpServletRequest request,
            HttpServletResponse response) {
        accountService.delete(delete);
        authService.logout(request, response);
    }
}
