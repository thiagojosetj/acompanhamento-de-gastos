package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED;
import static org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ;
import static org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW;

import br.com.acompanhamento.domain.Transaction;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@ActiveProfiles("synthetic-integration")
class LedgerWriteVisibilityTest {
    private static final String SCHEMA = "test_" + UUID.randomUUID().toString().replace("-", "");
    private static final LocalDate DATE = LocalDate.of(2026, 12, 1);

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired LedgerController ledger;
    @Autowired LedgerRepository repository;
    @Autowired LedgerOperationController operations;
    @Autowired LedgerAssignmentService assignments;
    @Autowired CategoryOperationService categoryOperations;
    @Autowired BudgetOperationService budgetOperations;
    @Autowired CategoryController categories;
    @Autowired AccountController accounts;
    @Autowired AccountOperationService accountOperations;
    @Autowired GoalOperationService goals;
    @Autowired ManualCsvService imports;
    @Autowired RefundService refunds;
    @Autowired TransferService transfers;
    @Autowired ManualInvoiceController invoices;
    @Autowired InstallmentLinkController installments;

    private String owner;
    private Principal principal;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = required("TEST_DB_URL");
        if (!url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        registry.add("spring.datasource.url", () -> url + "?currentSchema=" + SCHEMA);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.datasource.username", () -> required("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("TEST_DB_PASSWORD"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing test database setting: " + name);
        return value;
    }

    @BeforeEach
    void isolateOwner() {
        assertEquals(SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        owner = "synthetic-" + UUID.randomUUID();
        principal = () -> owner;
    }

    @Test
    void olderSnapshotCannotRefundSixtyTwiceOnOneHundred() {
        UUID original = entry(Transaction.Kind.EXPENSE);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        rejectStaleWrite(() -> activeRefunds(original),
                () -> refund(first, original, 60),
                () -> refund(second, original, 60));

        assertApplied(first, "REFUND_CREATE");
        assertNoReceipt(second);
        assertEquals(60L, refundedAmount(original));
        committed(() -> refund(second, original, 40));
        assertApplied(second, "REFUND_CREATE");
        assertEquals(2, activeRefunds(original));
        assertEquals(100L, refundedAmount(original));
    }

    @ParameterizedTest
    @CsvSource({"CATEGORY, false", "CATEGORY, true", "ACCOUNT, false", "ACCOUNT, true"})
    void olderSnapshotCannotReassignRefundedExpense(String action, boolean durable) {
        UUID original = entry(Transaction.Kind.EXPENSE);
        UUID value = "CATEGORY".equals(action)
                ? categories.create(new CategoryController.CategoryName("synthetic", null), principal).getBody().id()
                : account("synthetic");
        UUID first = UUID.randomUUID(), change = UUID.randomUUID();
        Runnable assign = () -> assign(durable, change, action, original, 0, value);
        rejectStaleWrite(() -> activeRefunds(original), () -> refund(first, original, 60), assign);

        assertApplied(first, "REFUND_CREATE");
        assertNoReceipt(change);
        assertAssignment(original, 0, null, null);
        committed(() -> refunds.apply(UUID.randomUUID(),
                new RefundService.Input("REFUND_DELETE", null, null, null, null, first), principal));
        assertEquals(0, activeRefunds(original));
        committed(assign);
        assertAssignment(original, 1, "CATEGORY".equals(action) ? value : null, "ACCOUNT".equals(action) ? value : null);
        if (durable) assertApplied(change, action);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void olderSnapshotCannotMoveLinkedTransferToItsOtherAccount(boolean durable) {
        UUID first = entry(Transaction.Kind.OWN_TRANSFER), second = entry(Transaction.Kind.OWN_TRANSFER);
        UUID from = account("synthetic-from"), to = account("synthetic-to");
        accounts.assign(first, new AccountController.Assignment(from, 0L), principal);
        accounts.assign(second, new AccountController.Assignment(to, 0L), principal);
        UUID link = UUID.randomUUID(), change = UUID.randomUUID();
        Runnable move = () -> assign(durable, change, "ACCOUNT", first, 1, to);
        rejectStaleWrite(() -> count("SELECT count(*) FROM transfer_members WHERE owner_id = ? "
                        + "AND transaction_id = ? AND unlinked_at IS NULL", owner, first),
                () -> transfers.apply(link, new TransferService.Input("TRANSFER_LINK", first, 1L, second, 1L, null), principal),
                move);

        assertApplied(link, "TRANSFER_LINK");
        assertNoReceipt(change);
        assertAssignment(first, 1, null, from);
        assertAssignment(second, 1, null, to);
        assertEquals(2, count("SELECT count(*) FROM transfer_members WHERE owner_id = ? AND link_id = ? "
                + "AND unlinked_at IS NULL", owner, link));
        committed(() -> transfers.apply(UUID.randomUUID(),
                new TransferService.Input("TRANSFER_UNLINK", null, null, null, null, link), principal));
        committed(move);
        assertAssignment(first, 2, null, to);
        if (durable) assertApplied(change, "ACCOUNT");
    }

    @Test
    void olderSnapshotCannotCreateEntryWithReservedCategoryKey() {
        UUID key = UUID.randomUUID();
        var category = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "synthetic", null);
        var expense = new LedgerController.NewEntry(DATE, "synthetic", 100L, Transaction.Kind.EXPENSE);
        rejectStaleWrite(() -> count("SELECT count(*) FROM category_operation_reservations "
                        + "WHERE owner_id = ? AND operation_id = ?", owner, key),
                () -> categoryOperations.reserve(key, category, principal),
                () -> ledger.create(expense, key, principal));

        assertNoReceipt(key);
        assertEquals(0, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
        assertEquals(category, categoryOperations.reserved(key, principal));
        committed(() -> categoryOperations.apply(key, category, principal));
        assertApplied(key, "CATEGORY_CREATE");
        assertEquals(1, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ?", owner, key));
        UUID other = UUID.randomUUID();
        committed(() -> ledger.create(expense, other, principal));
        assertApplied(other, "CREATE");
    }

    @Test
    void olderSnapshotCannotInsertPartiallyOverlappingInvoicePeriods() {
        UUID card = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        invoices.card(card, new ManualInvoiceController.CardInput("synthetic"), principal);
        rejectStaleWrite(() -> count("SELECT count(*) FROM manual_invoices WHERE owner_id = ? AND card_id = ?", owner, card),
                () -> invoices.invoice(first, period(card, 0, 9), principal),
                () -> invoices.invoice(second, period(card, 5, 14), principal));

        assertEquals("INVOICE", invoices.receipt(first, principal).status());
        assertStatus(404, () -> invoices.receipt(second, principal));
        committed(() -> invoices.invoice(second, period(card, 10, 19), principal));
        assertEquals("INVOICE", invoices.receipt(second, principal).status());
        assertEquals(2, count("SELECT count(*) FROM manual_invoices WHERE owner_id = ? AND card_id = ?", owner, card));
    }

    @Test
    void olderSnapshotCannotRecreateAnInstallmentLinkAfterCancellation() {
        UUID plan = UUID.randomUUID(), purchase = entry(Transaction.Kind.CARD_PURCHASE), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) "
                + "VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, ?)", plan, owner, UUID.randomUUID(), DATE);
        var input = new InstallmentLinkController.Input(plan, 1L, purchase, 0L);
        rejectStaleWrite(() -> count("SELECT count(*) FROM installment_link_cancellations WHERE owner_id = ? AND id = ?", owner, operation),
                () -> installments.cancel(operation, principal), () -> installments.link(operation, input, principal));
        assertEquals(new InstallmentLinkController.Receipt(false, true), installments.receipt(operation, principal));
        assertEquals(0, count("SELECT count(*) FROM installment_links WHERE owner_id = ?", owner));
        UUID another = UUID.randomUUID();
        committed(() -> installments.link(another, input, principal));
        assertEquals(new InstallmentLinkController.Receipt(true, false), installments.receipt(another, principal));
    }

    @Test
    void olderSnapshotCannotBuildACategoryCycleAfterTheOtherParentChanges() {
        UUID a = categories.create(new CategoryController.CategoryName("synthetic a", null), principal).getBody().id();
        UUID b = categories.create(new CategoryController.CategoryName("synthetic b", null), principal).getBody().id();
        rejectStaleWrite(() -> count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ? AND parent_id = ?", owner, b, a),
                () -> categories.changeParent(b, new CategoryController.ParentChange(a), principal),
                () -> categories.changeParent(a, new CategoryController.ParentChange(b), principal));
        assertEquals(1, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ? AND parent_id IS NULL", owner, a));
        committed(() -> categories.changeParent(b, new CategoryController.ParentChange(null), principal));
        committed(() -> categories.changeParent(a, new CategoryController.ParentChange(b), principal));
        assertEquals(1, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ? AND parent_id = ?", owner, a, b));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELETE", "EDIT"})
    void editAndDeleteCannotClaimAnotherActionsReservation(String action) {
        UUID manual = entry(Transaction.Kind.EXPENSE), key = UUID.randomUUID();
        var reserved = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "synthetic", null);
        categoryOperations.reserve(key, reserved, principal);
        var input = "EDIT".equals(action)
                ? new LedgerOperationController.Input(action, manual, 0L, DATE, "synthetic edited", 101L, Transaction.Kind.EXPENSE)
                : new LedgerOperationController.Input(action, manual, 0L, null, null, null, null);
        assertStatus(409, () -> operations.apply(key, input, principal));
        assertNoReceipt(key);
        assertEquals(reserved, categoryOperations.reserved(key, principal));
        assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? "
                + "AND amount_minor = 100 AND revision = 0 AND deleted_at IS NULL", owner, manual));
        categoryOperations.apply(key, reserved, principal);
        assertApplied(key, "CATEGORY_CREATE");
        UUID retry = UUID.randomUUID();
        operations.apply(retry, input, principal);
        assertApplied(retry, action);
    }

    @Test
    void legacyReceiptsAndBoundaryEditsRemainAvailableAfterGuardedInsert() {
        UUID create = UUID.randomUUID(), manual = UUID.randomUUID();
        repository.insert(manual, create, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE);
        assertEquals(new LedgerOperationController.Receipt("APPLIED", "CREATE", manual), operations.receipt(create, principal));
        assertStatus(404, () -> operations.receipt(create, () -> "unrelated"));
        long revision = 0;
        for (long amount : new long[]{1, 99_999_999_999L}) {
            UUID key = UUID.randomUUID();
            LocalDate date = amount == 1 ? LocalDate.of(1, 1, 1) : LocalDate.of(9998, 12, 31);
            String description = "a".repeat(120);
            var edit = new LedgerOperationController.Input("EDIT", manual, revision, date, description, amount, Transaction.Kind.EXPENSE);
            operations.apply(key, edit, principal);
            operations.apply(key, edit, principal);
            assertEquals(new LedgerOperationController.Receipt("APPLIED", "EDIT", manual), operations.receipt(key, principal));
            assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? "
                    + "AND revision = ? AND amount_minor = ? AND description = ? AND occurred_on = ?",
                    owner, manual, ++revision, amount, description, date));
        }
    }

    @Test
    void guardedWritesRetainTheOriginalAdvisoryKeysUntilCommit() {
        UUID operation = UUID.randomUUID(), installment = UUID.randomUUID(), finance = UUID.randomUUID();
        verifyLock(owner + ":" + operation, 2, () -> operations.cancel(operation, principal));
        verifyLock(installment.toString(), 0, () -> installments.cancel(installment, principal));
        verifyLock(finance.toString(), 1, () -> invoices.cancel(finance, principal));
        verifyLock(owner, 0, () -> categories.create(new CategoryController.CategoryName("synthetic", null), principal));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANCELED", "CATEGORY_CREATE"})
    void repositoryInsertRejectsCanceledOrOtherwiseUsedKeys(String outcome) {
        UUID key = UUID.randomUUID();
        if ("CANCELED".equals(outcome)) {
            operations.cancel(key, principal);
        } else {
            var input = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "synthetic", null);
            categoryOperations.reserve(key, input, principal);
            categoryOperations.apply(key, input, principal);
        }
        var receipt = operations.receipt(key, principal);
        assertEquals("CANCELED".equals(outcome) ? new LedgerOperationController.Receipt("CANCELED", null, null)
                : new LedgerOperationController.Receipt("APPLIED", "CATEGORY_CREATE", null), receipt);
        assertStatus(409, () -> repository.insert(UUID.randomUUID(), key, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
        assertEquals(0, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND request_id = ?", owner, key));
        assertEquals(receipt, operations.receipt(key, principal));

        String other = "synthetic-" + UUID.randomUUID();
        UUID manual = UUID.randomUUID();
        assertEquals(manual, repository.insert(manual, key, other, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
        assertEquals(new LedgerOperationController.Receipt("APPLIED", "CREATE", manual), operations.receipt(key, () -> other));
    }

    @Test
    void repositoryReplaysOnlyTheOriginalCreatePayload() {
        UUID key = UUID.randomUUID();
        var entry = new LedgerController.NewEntry(DATE, "synthetic", 100L, Transaction.Kind.EXPENSE);
        UUID manual = ledger.create(entry, key, principal).getBody().id();
        assertEquals(manual, repository.insert(UUID.randomUUID(), key, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
        assertEquals(manual, ledger.create(entry, key, principal).getBody().id());
        assertStatus(409, () -> repository.insert(UUID.randomUUID(), key, owner, DATE, "synthetic", 101, Transaction.Kind.EXPENSE));
        assertEquals(new LedgerOperationController.Receipt("APPLIED", "CREATE", manual), operations.receipt(key, principal));
        assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND amount_minor = 100", owner));
    }

    @Test
    void reservationsBlockDirectInsertAndTheirApplyHoldsTheOperationLock() {
        UUID category = UUID.randomUUID(), budget = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "synthetic", null);
        categoryOperations.reserve(category, create, principal);
        assertStatus(409, () -> repository.insert(UUID.randomUUID(), category, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
        assertEquals(create, categoryOperations.reserved(category, principal));
        verifyLock(owner + ":" + category, 2, () -> categoryOperations.apply(category, create, principal));
        assertApplied(category, "CATEGORY_CREATE");

        var limit = new BudgetOperationService.Input("2026-12", category, 200L, null);
        budgetOperations.reserve(budget, limit, principal);
        assertStatus(409, () -> repository.insert(UUID.randomUUID(), budget, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
        assertEquals(limit, budgetOperations.reserved(budget, principal));
        verifyLock(owner + ":" + budget, 2, () -> budgetOperations.apply(budget, limit, principal));
        assertApplied(budget, "BUDGET_SET");
        assertEquals(1, count("SELECT count(*) FROM monthly_category_budgets WHERE owner_id = ? AND category_id = ? "
                + "AND budget_month = DATE '2026-12-01' AND amount_minor = 200", owner, category));
        assertEquals(0, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
    }

    @Test
    void aKeyAlreadyReservedForBothActionsRequiresExplicitCancellation() {
        UUID root = categories.create(new CategoryController.CategoryName("root", null), principal).getBody().id();
        UUID key = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "other", null);
        var budget = new BudgetOperationService.Input("2026-12", root, 200L, null);
        categoryOperations.reserve(key, create, principal);
        // Model a pre-existing collision. The two reservation tables have separate primary keys.
        jdbc.update("INSERT INTO budget_operation_reservations (owner_id, operation_id, budget_month, category_id, amount_minor) "
                + "VALUES (?, ?, DATE '2026-12-01', ?, 200)", owner, key, root);

        assertStatus(409, () -> categoryOperations.apply(key, create, principal));
        assertStatus(409, () -> budgetOperations.apply(key, budget, principal));
        assertEquals(create, categoryOperations.reserved(key, principal));
        assertEquals(budget, budgetOperations.reserved(key, principal));
        assertNoReceipt(key);
        assertEquals(0, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ?", owner, key));
        assertEquals(0, count("SELECT count(*) FROM monthly_category_budgets WHERE owner_id = ?", owner));

        operations.cancel(key, principal);
        assertStatus(404, () -> categoryOperations.reserved(key, principal));
        assertStatus(404, () -> budgetOperations.reserved(key, principal));
        assertStatus(409, () -> categoryOperations.reserve(key, create, principal));
        assertStatus(409, () -> budgetOperations.reserve(key, budget, principal));
        assertEquals(new LedgerOperationController.Receipt("CANCELED", null, null), operations.receipt(key, principal));
    }

    @Test
    void retryingAnAppliedReservationRequiresItsOriginalActionAndPayload() {
        UUID category = UUID.randomUUID(), budget = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "original", null);
        var limit = new BudgetOperationService.Input("2026-12", category, 200L, null);
        categoryOperations.reserve(category, create, principal);
        categoryOperations.apply(category, create, principal);
        budgetOperations.reserve(budget, limit, principal);
        budgetOperations.apply(budget, limit, principal);

        categoryOperations.reserve(category, create, principal);
        budgetOperations.reserve(budget, limit, principal);
        var renamed = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "changed", null);
        var changed = new BudgetOperationService.Input("2026-12", category, 201L, null);
        assertStatus(409, () -> categoryOperations.reserve(category, renamed, principal));
        assertStatus(409, () -> budgetOperations.reserve(budget, changed, principal));
        assertStatus(409, () -> categoryOperations.apply(category, renamed, principal));
        assertStatus(409, () -> budgetOperations.apply(budget, changed, principal));
        assertEquals(1, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ? AND name = 'original'", owner, category));
        assertEquals(1, count("SELECT count(*) FROM monthly_category_budgets WHERE owner_id = ? AND category_id = ? "
                + "AND budget_month = DATE '2026-12-01' AND amount_minor = 200", owner, category));
        assertStatus(409, () -> categoryOperations.reserve(budget, create, principal));
        assertStatus(409, () -> budgetOperations.reserve(category, limit, principal));
        assertStatus(404, () -> categoryOperations.reserved(category, principal));
        assertStatus(404, () -> budgetOperations.reserved(budget, principal));
        assertApplied(category, "CATEGORY_CREATE");
        assertApplied(budget, "BUDGET_SET");
    }

    @Test
    void applyingAReservedCategoryRechecksWhetherItsParentIsStillARoot() {
        UUID first = categories.create(new CategoryController.CategoryName("first", null), principal).getBody().id();
        UUID second = categories.create(new CategoryController.CategoryName("second", null), principal).getBody().id();
        UUID child = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "child", first);
        categoryOperations.reserve(child, create, principal);
        categories.changeParent(first, new CategoryController.ParentChange(second), principal);
        assertStatus(409, () -> categoryOperations.apply(child, create, principal));
        assertEquals(create, categoryOperations.reserved(child, principal));
        assertNoReceipt(child);
        assertEquals(0, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ?", owner, child));

        categories.changeParent(first, new CategoryController.ParentChange(null), principal);
        categoryOperations.apply(child, create, principal);
        assertApplied(child, "CATEGORY_CREATE");
        assertEquals(1, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ? AND parent_id = ?",
                owner, child, first));
    }

    @Test
    void aReservationBlocksRefundsAndImports() {
        UUID original = entry(Transaction.Kind.EXPENSE);
        assertReservationBlocks("REFUND_CREATE", key -> refund(key, original, 60));
        assertEquals(60L, refundedAmount(original));

        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\nrow,2026-12-01,Synthetic,123,EXPENSE");
        assertReservationBlocks("IMPORT", key -> imports.apply(owner, key, "synthetic-digest", rows));
        assertEquals(1, count("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", owner));
    }

    @Test
    void aReservationBlocksTransfersAndAccountAssignments() {
        UUID first = entry(Transaction.Kind.OWN_TRANSFER), second = entry(Transaction.Kind.OWN_TRANSFER);
        UUID from = account("synthetic-from"), to = account("synthetic-to");
        accounts.assign(first, new AccountController.Assignment(from, 0L), principal);
        assertReservationBlocks("ACCOUNT", key -> assignments.apply(key, "ACCOUNT", second, 0, to, principal));
        assertAssignment(second, 1, null, to);
        var link = new TransferService.Input("TRANSFER_LINK", first, 1L, second, 1L, null);
        assertReservationBlocks("TRANSFER_LINK", key -> transfers.apply(key, link, principal));
        assertEquals(2, count("SELECT count(*) FROM transfer_members WHERE owner_id = ? AND unlinked_at IS NULL", owner));
    }

    @Test
    void aReservationBlocksAccountAndGoalCreation() {
        var account = new AccountOperationService.Input("ACCOUNT_CREATE", null, null, null, "synthetic", "ACCOUNT", null, null);
        assertReservationBlocks("ACCOUNT_CREATE", key -> accountOperations.apply(key, account, principal));
        var goal = new GoalOperationService.Input("GOAL_CREATE", null, null, "synthetic", 100L, null, null, null, false);
        assertReservationBlocks("GOAL_CREATE", key -> goals.apply(key, goal, principal));
    }

    private void assertReservationBlocks(String action, Consumer<UUID> apply) {
        UUID reserved = UUID.randomUUID(), free = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "reserved", null);
        categoryOperations.reserve(reserved, create, principal);
        assertStatus(409, () -> apply.accept(reserved));
        assertNoReceipt(reserved);
        assertEquals(create, categoryOperations.reserved(reserved, principal));

        UUID root = categories.create(new CategoryController.CategoryName("root " + action, null), principal).getBody().id();
        UUID budget = UUID.randomUUID();
        var limit = new BudgetOperationService.Input("2026-12", root, 200L, null);
        budgetOperations.reserve(budget, limit, principal);
        assertStatus(409, () -> apply.accept(budget));
        assertNoReceipt(budget);
        assertEquals(limit, budgetOperations.reserved(budget, principal));

        verifyLock(owner + ":" + free, 2, () -> apply.accept(free));
        assertApplied(free, action);
    }

    @Test
    void addingInvoiceItemHoldsItsFinanceLockUntilCommit() {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID(), item = UUID.randomUUID();
        UUID purchase = entry(Transaction.Kind.CARD_PURCHASE);
        invoices.card(card, new ManualInvoiceController.CardInput("synthetic"), principal);
        invoices.invoice(invoice, period(card, 0, 9), principal);
        var input = new ManualInvoiceController.ItemInput(invoice, purchase, 0L);
        verifyLock(item.toString(), 1, () -> invoices.item(item, input, principal));
        assertEquals("ITEM", invoices.receipt(item, principal).status());
        assertStatus(409, () -> invoices.cancel(item, principal));
    }

    @Test
    void deletingCategoryHoldsTheHierarchyLockUntilCommit() {
        UUID category = categories.create(new CategoryController.CategoryName("synthetic", null), principal).getBody().id();
        verifyLock(owner, 0, () -> categories.delete(category, principal));
        assertEquals(0, count("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ?", owner, category));
    }

    private void verifyLock(String key, long namespace, Runnable action) {
        committed(() -> {
            action.run();
            committed(() -> assertEquals(Boolean.FALSE, tryLock(key, namespace)));
        });
        committed(() -> assertEquals(Boolean.TRUE, tryLock(key, namespace)));
    }

    private Boolean tryLock(String key, long namespace) {
        return jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtextextended(?, ?))", Boolean.class, key, namespace);
    }

    private LedgerRepository.ImportRow importRow(String externalId, UUID request) {
        var row = new ManualCsv.Row(externalId, DATE, "synthetic", 100, Transaction.Kind.EXPENSE);
        return new LedgerRepository.ImportRow(UUID.randomUUID(), request, row);
    }

    @Test
    void importsKeepEachGeneratedOperationLockUntilTheBatchCommits() {
        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\n"
                + "first,2026-12-01,Synthetic,123,EXPENSE\nsecond,2026-12-02,Synthetic,200,INCOME");
        var requests = new java.util.ArrayList<UUID>();
        committed(() -> {
            imports.apply(owner, UUID.randomUUID(), "synthetic", rows);
            requests.addAll(jdbc.queryForList("SELECT request_id FROM manual_transactions WHERE owner_id = ?", UUID.class, owner));
            assertEquals(2, requests.size());
            assertNotEquals(requests.get(0), requests.get(1));
            committed(() -> requests.forEach(id -> assertEquals(Boolean.FALSE, tryLock(owner + ":" + id, 2))));
        });
        committed(() -> requests.forEach(id -> assertEquals(Boolean.TRUE, tryLock(owner + ":" + id, 2))));
    }

    @Test
    void aReservedImportLineRejectsTheWholeGroupWithoutConsumingTheReservation() {
        var category = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "reserved", null);
        categoryOperations.reserve(category, create, principal);
        UUID root = categories.create(new CategoryController.CategoryName("root", null), principal).getBody().id();
        var limit = new BudgetOperationService.Input("2026-12", root, 200L, null);
        UUID budget = UUID.randomUUID();
        budgetOperations.reserve(budget, limit, principal);
        UUID canceled = UUID.randomUUID();
        operations.cancel(canceled, principal);
        UUID legacy = UUID.randomUUID();
        repository.insert(UUID.randomUUID(), legacy, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE);
        UUID operation = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        for (UUID blocked : java.util.List.of(category, budget, canceled, legacy, operation, fresh)) {
            var batch = java.util.List.of(importRow("first", fresh), importRow("second", blocked));
            assertStatus(409, () -> committed(() -> repository.insertImports(owner, operation, batch)));
        }
        assertEquals(create, categoryOperations.reserved(category, principal));
        assertEquals(limit, budgetOperations.reserved(budget, principal));
        assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
        assertEquals(0, count("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", owner));
        assertNoReceipt(operation);
    }

    @Test
    void importedRequestsCannotUseAnOutdatedSnapshotOrAnotherOwnersReservation() {
        UUID reserved = UUID.randomUUID();
        var create = new CategoryOperationService.Input("CATEGORY_CREATE", null, null, "reserved", null);
        var batch = java.util.List.of(importRow("first", UUID.randomUUID()), importRow("second", reserved));
        rejectStaleWrite(() -> count("SELECT count(*) FROM category_operation_reservations WHERE owner_id = ? AND operation_id = ?", owner, reserved),
                () -> categoryOperations.reserve(reserved, create, principal),
                () -> repository.insertImports(owner, UUID.randomUUID(), batch));
        assertEquals(0, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
        String other = "synthetic-" + UUID.randomUUID();
        committed(() -> repository.insertImports(other, UUID.randomUUID(), batch));
        assertEquals(2, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", other));
        assertEquals(create, categoryOperations.reserved(reserved, principal));
    }

    @Test
    void directRepositoryInsertKeepsItsReservationLockUntilTheRowIsWritten() {
        jdbc.execute("""
                CREATE FUNCTION verify_insert_lock() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_locks WHERE pid = pg_backend_pid() AND locktype = 'advisory' AND granted) THEN
                        RAISE EXCEPTION 'Missing operation lock during synthetic insert';
                    END IF;
                    RETURN NEW;
                END $$
                """);
        jdbc.execute("CREATE TRIGGER verify_insert_lock BEFORE INSERT ON manual_transactions "
                + "FOR EACH ROW EXECUTE FUNCTION verify_insert_lock()");
        try {
            var unwrapped = new LedgerRepository(jdbc);
            UUID key = UUID.randomUUID(), manual = UUID.randomUUID();
            assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> unwrapped.insert(manual, key, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
            assertEquals(0, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
            assertEquals(manual, repository.insert(manual, key, owner, DATE, "synthetic", 100, Transaction.Kind.EXPENSE));
            assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", owner));
        } finally {
            jdbc.execute("DROP TRIGGER verify_insert_lock ON manual_transactions");
            jdbc.execute("DROP FUNCTION verify_insert_lock()");
        }
    }

    // Keep the reader's real PostgreSQL snapshot open while another connection commits the first write.
    private void rejectStaleWrite(IntSupplier visibleRows, Runnable firstWrite, Runnable attempt) {
        var reader = new TransactionTemplate(transactions);
        reader.setIsolationLevel(ISOLATION_REPEATABLE_READ);
        assertStatus(409, () -> reader.executeWithoutResult(status -> {
            assertEquals("repeatable read", jdbc.queryForObject("SHOW transaction_isolation", String.class));
            Integer pid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
            assertEquals(0, visibleRows.getAsInt());
            committed(() -> {
                assertNotEquals(pid, jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                firstWrite.run();
                assertEquals(1, visibleRows.getAsInt());
            });
            assertEquals(0, visibleRows.getAsInt());
            attempt.run();
        }));
        assertEquals(1, visibleRows.getAsInt());
        // A fresh transaction must reject the same conflicting payload on its business rule.
        assertStatus(409, () -> committed(attempt));
        assertEquals(1, visibleRows.getAsInt());
    }

    private void committed(Runnable action) {
        var writer = new TransactionTemplate(transactions);
        writer.setPropagationBehavior(PROPAGATION_REQUIRES_NEW);
        writer.setIsolationLevel(ISOLATION_READ_COMMITTED);
        writer.executeWithoutResult(status -> {
            assertEquals("read committed", jdbc.queryForObject("SHOW transaction_isolation", String.class));
            action.run();
        });
    }

    private static void assertStatus(int expected, Runnable action) {
        var refusal = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(expected, refusal.getStatusCode().value());
    }

    private UUID entry(Transaction.Kind kind) {
        var input = new LedgerController.NewEntry(DATE, "synthetic", 100L, kind);
        return ledger.create(input, UUID.randomUUID(), principal).getBody().id();
    }

    private UUID account(String name) {
        return accounts.create(new AccountController.AccountInput(name, "ACCOUNT"), principal).getBody().id();
    }

    private void refund(UUID operation, UUID original, long amount) {
        refunds.apply(operation, new RefundService.Input("REFUND_CREATE", original, 0L, DATE, amount, null), principal);
    }

    private int activeRefunds(UUID original) {
        return count("SELECT count(*) FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL",
                owner, original);
    }

    private long refundedAmount(UUID original) {
        return jdbc.queryForObject("SELECT sum(amount_minor) FROM manual_refunds "
                + "WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL", Long.class, owner, original);
    }

    private void assign(boolean durable, UUID operation, String action, UUID target, long revision, UUID value) {
        if (durable) assignments.apply(operation, action, target, revision, value, principal);
        else if ("CATEGORY".equals(action)) categories.assign(target, new CategoryController.Assignment(value, revision), principal);
        else accounts.assign(target, new AccountController.Assignment(value, revision), principal);
    }

    private void assertAssignment(UUID target, long revision, UUID category, UUID account) {
        assertEquals(1, count("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? "
                + "AND revision = ? AND category_id IS NOT DISTINCT FROM ?::uuid AND account_id IS NOT DISTINCT FROM ?::uuid",
                owner, target, revision, category, account));
    }

    private static ManualInvoiceController.InvoiceInput period(UUID card, int start, int end) {
        return new ManualInvoiceController.InvoiceInput(card, DATE.plusDays(start), DATE.plusDays(end), DATE.plusDays(end + 5), 100L);
    }

    private void assertApplied(UUID operation, String action) {
        var receipt = operations.receipt(operation, principal);
        assertEquals("APPLIED", receipt.status());
        assertEquals(action, receipt.action());
    }

    private void assertNoReceipt(UUID operation) {
        assertStatus(404, () -> operations.receipt(operation, principal));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }
}
