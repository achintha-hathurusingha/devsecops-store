package com.devops.store.ledger;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/ledger")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin ledger", description = "Read-only view of the money")
public class AdminLedgerController {

    private final Ledger ledger;

    public AdminLedgerController(Ledger ledger) {
        this.ledger = ledger;
    }

    @GetMapping
    @Operation(summary = "Account balances, and whether the books add up")
    public ResponseEntity<LedgerDtos.TrialBalance> trialBalance() {
        return ResponseEntity.ok(ledger.trialBalance());
    }
}
