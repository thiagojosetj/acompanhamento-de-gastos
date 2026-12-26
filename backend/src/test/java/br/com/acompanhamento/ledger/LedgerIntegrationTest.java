package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import br.com.acompanhamento.domain.Transaction;
import br.com.acompanhamento.integration.pluggy.PassportClient;
import br.com.acompanhamento.integration.pluggy.PassportImportHistory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("synthetic-integration")
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class LedgerIntegrationTest {
    private static final String SCHEMA = "test_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired MockMvc mvc;
    @Autowired GoalOperationService goalOperations;
    @Autowired CategoryOperationService categoryOperations;
    @Autowired BudgetOperationService budgetOperations;
    @Autowired GoalOperationService goalService;
    @Autowired JdbcTemplate jdbc;
    @Autowired ReconciliationRepository reconciliation;
    @Autowired LedgerRepository ledger;
    @Autowired LedgerController ledgerController;
    @Autowired LedgerOperationController ledgerOperations;
    @Autowired AccountOperationController accountOperations;
    @Autowired AccountCommitmentService accountCommitmentService;
    @Autowired RefundService refundService;
    @Autowired MonthlyEvolutionService evolutionService;
    @Autowired RefundController refundController;
    @Autowired AccountCommitmentController accountCommitments;
    @Autowired AccountOperationService accountOperationService;
    @Autowired TransferService transferService;
    @Autowired ManualCsvService manualCsvService;
    @Autowired PassportImportHistory passportHistory;
    @Autowired CategoryController categories;
    @Autowired AccountController accounts;
    @Autowired BudgetController budgets;
    @Autowired RecurrenceController recurrences;
    @Autowired InstallmentController installments;
    @Autowired InstallmentLinkController installmentLinks;
    @Autowired ManualInvoiceController manualInvoices;
    @Autowired LocalConsentRepository consent;
    @Autowired IdempotentCaptureRepository captures;
    @Autowired ConflictReviewRepository conflictReviews;
    @Autowired CredentialVaultRepository credentialVault;
    @Autowired SyntheticBatchService batches;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    private String alice;
    private String bob;

    @Test
    void passportHistoryComparesCurrentAndOriginalImportRowsInOneOwner() {
        String header = "id,date,description,amount_minor,kind\n";
        String[] ids = {"expense","payment","income","card","creditCard","transfer","editedDate","editedDesc",
                "editedAmount","editedKind","deleted","differentDate","differentDesc","differentAmount","wrongDirection"};
        String[] kinds = {"EXPENSE","INVOICE_PAYMENT","INCOME","CARD_PURCHASE","CARD_PURCHASE","OWN_TRANSFER",
                "EXPENSE","EXPENSE","EXPENSE","EXPENSE","EXPENSE","EXPENSE","EXPENSE","EXPENSE","INCOME"};
        var csv = new StringBuilder(header);
        for (int i = 0; i < ids.length; i++) {
            csv.append(ids[i]).append(",2026-12-01,Synthetic,100,").append(kinds[i]).append('\n');
        }
        manualCsvService.apply(alice, UUID.randomUUID(), "synthetic-a", ManualCsv.parse(csv.toString().stripTrailing()));
        manualCsvService.apply(bob, UUID.randomUUID(), "synthetic-b", ManualCsv.parse(header
                + "otherOwner,2026-12-01,Synthetic,100,EXPENSE"));
        for (String edited : List.of("editedDate", "editedDesc", "editedAmount", "editedKind", "deleted")) {
            UUID id = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = ?",
                    UUID.class, alice, edited);
            switch (edited) {
                case "editedDate" -> jdbc.update("UPDATE manual_transactions SET occurred_on = DATE '2026-12-02' WHERE owner_id = ? AND id = ?", alice, id);
                case "editedDesc" -> jdbc.update("UPDATE manual_transactions SET description = 'Changed' WHERE owner_id = ? AND id = ?", alice, id);
                case "editedAmount" -> jdbc.update("UPDATE manual_transactions SET amount_minor = 101 WHERE owner_id = ? AND id = ?", alice, id);
                case "editedKind" -> jdbc.update("UPDATE manual_transactions SET kind = 'INVOICE_PAYMENT' WHERE owner_id = ? AND id = ?", alice, id);
                default -> jdbc.update("UPDATE manual_transactions SET deleted_at = now() WHERE owner_id = ? AND id = ?", alice, id);
            }
        }

        var bank = new java.util.ArrayList<PassportClient.Movement>();
        for (String id : List.of("expense","payment","income","transfer","editedDate","editedDesc","editedAmount","editedKind",
                "deleted","differentDate","differentDesc","differentAmount","wrongDirection","otherOwner","missing")) {
            bank.add(new PassportClient.Movement(id, "differentDate".equals(id) ? "2026-12-02" : "2026-12-01",
                    "differentDesc".equals(id) ? "Changed" : "Synthetic", "differentAmount".equals(id) ? "-101"
                    : "income".equals(id) ? "100" : "-100", "income".equals(id) ? "CREDIT" : "DEBIT"));
        }
        var card = List.of(new PassportClient.Movement("card", "2026-12-01", "Synthetic", "-100", "DEBIT"),
                new PassportClient.Movement("creditCard", "2026-12-01", "Synthetic", "100", "CREDIT"));
        var accountsToCheck = List.of(new PassportClient.Account("bank", false, bank, 0), new PassportClient.Account("card", true, card, 0));
        var result = passportHistory.compare(alice, accountsToCheck);
        assertEquals(bank.size() + card.size(), result.size());
        for (String expected : List.of("expense", "payment", "income", "card")) {
            assertEquals(PassportImportHistory.State.IMPORTED, result.get(expected));
        }
        for (String expected : List.of("otherOwner", "missing")) {
            assertEquals(PassportImportHistory.State.NEW, result.get(expected));
        }
        for (String expected : List.of("creditCard", "transfer", "editedDate", "editedDesc", "editedAmount", "editedKind",
                "deleted", "differentDate", "differentDesc", "differentAmount", "wrongDirection")) {
            assertEquals(PassportImportHistory.State.CHECK, result.get(expected));
        }
        assertEquals(PassportImportHistory.State.NEW, passportHistory.compare(bob, accountsToCheck).get("expense"));
        assertEquals(PassportImportHistory.State.IMPORTED, passportHistory.compare(bob, accountsToCheck).get("otherOwner"));
        assertEquals(ids.length, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Integer.class, alice));
    }

    @Test
    void competingDifferentReservationsCannotShareAnOperation() throws Exception {
        UUID category=UUID.randomUUID(),operation=UUID.randomUUID();jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        var budget=new BudgetOperationService.Input("2026-12",category,100L,null);var cat=new CategoryOperationService.Input("CATEGORY_CREATE",null,null,"synthetic new",null);
        var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try{budgetOperations.reserve(operation,budget,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            var b=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try{categoryOperations.reserve(operation,cat,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            start.countDown();org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204,409),java.util.Set.of(a.get(),b.get()));
            org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT (SELECT count(*) FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?) + (SELECT count(*) FROM category_operation_reservations WHERE owner_id=? AND operation_id=?)",Integer.class,alice,operation,alice,operation));
            ledgerOperations.cancel(operation,()->alice);
        } finally {pool.shutdownNow();}
    }

    @Test
    void reservationsAndOtherLedgerOperationsAreMutuallyExclusive() throws Exception {
        UUID category=UUID.randomUUID(),operation=UUID.randomUUID(),legacy=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        var budget=new BudgetOperationService.Input("2026-12",category,100L,null);
        var cat=new CategoryOperationService.Input("CATEGORY_CREATE",null,null,"synthetic new",null);
        categoryOperations.reserve(operation,cat,()->alice);
        categoryOperations.reserve(operation,cat,()->alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.reserve(operation,new CategoryOperationService.Input("CATEGORY_CREATE",null,null,"different",null),()->alice));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->budgetOperations.reserve(operation,budget,()->alice));
        var goal=new GoalOperationService.Input("GOAL_CREATE",null,null,"synthetic",100L,null,null,null,false);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->goalOperations.apply(operation,goal,()->alice));
        ledgerOperations.cancel(operation,()->alice);
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM category_operation_reservations WHERE owner_id=? AND operation_id=?",Integer.class,alice,operation));
        UUID reverse=UUID.randomUUID(); budgetOperations.reserve(reverse,budget,()->alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.reserve(reverse,cat,()->alice));
        String entry="{\"date\":\"2026-12-01\",\"description\":\"synthetic\",\"amountMinor\":100,\"kind\":\"EXPENSE\"}";
        mvc.perform(post("/api/transactions").header("Idempotency-Key",reverse.toString()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(entry)).andExpect(status().isConflict());
        ledgerOperations.cancel(reverse,()->alice);
        jdbc.update("INSERT INTO manual_transactions(owner_id,id,request_id,occurred_on,description,amount_minor,kind,original_occurred_on,original_description,original_amount_minor,original_kind) VALUES (?,?,?,'2026-12-01','synthetic',100,'EXPENSE','2026-12-01','synthetic',100,'EXPENSE')",alice,UUID.randomUUID(),legacy);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->budgetOperations.reserve(legacy,budget,()->alice));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.reserve(legacy,cat,()->alice));
    }

    @Test
    void categoryCancellationPreventsLateReservationAndCreation() throws Exception {
        UUID op=UUID.randomUUID(); var input=new CategoryOperationService.Input("CATEGORY_CREATE",null,null,"synthetic",null);
        categoryOperations.reserve(op,input,()->alice);ledgerOperations.cancel(op,()->alice);
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM category_operation_reservations WHERE owner_id=? AND operation_id=?",Integer.class,alice,op));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.reserve(op,input,()->alice));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.apply(op,input,()->alice));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM manual_categories WHERE owner_id=? AND id=?",Integer.class,alice,op));
    }
    @Test
    void categoryLegacyRenameMakesQueuedDurableRenameStale() throws Exception {
        UUID id=UUID.randomUUID(),op=UUID.randomUUID();jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,id,"synthetic");
        var input=new CategoryOperationService.Input("CATEGORY_RENAME",id,0L,"durable",null);categoryOperations.reserve(op,input,()->alice);
        var locked=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var legacy=pool.submit(()->{new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status->{categories.rename(id,new CategoryController.CategoryName("legacy",null),()->alice);locked.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}});return null;});
            locked.await(); var durable=pool.submit(()->{try{categoryOperations.apply(op,input,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            release.countDown();legacy.get();org.junit.jupiter.api.Assertions.assertEquals(409,durable.get());
            org.junit.jupiter.api.Assertions.assertEquals("legacy",jdbc.queryForObject("SELECT name FROM manual_categories WHERE owner_id=? AND id=?",String.class,alice,id));
        } finally {release.countDown();pool.shutdownNow();}
    }

    @Test
    void concurrentCategoryParentChangesCannotCreateCycle() throws Exception {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(), opA=UUID.randomUUID(),opB=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?),(?,?,?)",alice,a,"synthetic a",alice,b,"synthetic b");
        var one=new CategoryOperationService.Input("CATEGORY_PARENT",a,0L,null,b);var two=new CategoryOperationService.Input("CATEGORY_PARENT",b,0L,null,a);
        categoryOperations.reserve(opA,one,()->alice);categoryOperations.reserve(opB,two,()->alice);
        var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var x=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try{categoryOperations.apply(opA,one,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            var y=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try{categoryOperations.apply(opB,two,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            start.countDown();org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204,409),java.util.Set.of(x.get(),y.get()));
            org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM manual_categories WHERE owner_id=? AND id IN (?,?) AND parent_id IS NOT NULL",Integer.class,alice,a,b));
        } finally {pool.shutdownNow();}
    }
    @Test
    void failedCategoryCreateDoesNotConsumeIdentityAndReferencedDeleteIsRejected() throws Exception {
        UUID existing=UUID.randomUUID(), operation=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,existing,"synthetic");
        var duplicate=new CategoryOperationService.Input("CATEGORY_CREATE",null,null,"synthetic",null);
        categoryOperations.reserve(operation,duplicate,()->alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.apply(operation,duplicate,()->alice));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM category_identity_tombstones WHERE id=?",Integer.class,operation));
        jdbc.update("INSERT INTO monthly_category_budgets(owner_id,category_id,budget_month,amount_minor) VALUES (?,?,'2026-12-01',0)",alice,existing);
        UUID deletion=UUID.randomUUID();var payload=new CategoryOperationService.Input("CATEGORY_DELETE",existing,0L,null,null);categoryOperations.reserve(deletion,payload,()->alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->categoryOperations.apply(deletion,payload,()->alice));
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM manual_categories WHERE owner_id=? AND id=?",Integer.class,alice,existing));
    }

    @Test
    void deletedLegacyCategoryIdentityCannotBeReused() {
        UUID category=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        categories.delete(category,()->alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic new"));
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM category_identity_tombstones WHERE id=?",Integer.class,category));
    }

    @Test
    void durableCategoriesRejectStaleLegacyChangesAndPreserveOwner() throws Exception {
        UUID operation=UUID.randomUUID(), rename=UUID.randomUUID();
        String create="{\"action\":\"CATEGORY_CREATE\",\"categoryId\":null,\"revision\":null,\"name\":\"synthetic\",\"parentId\":null}";
        mvc.perform(put("/api/ledger-operations/"+operation+"/category-reservation").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+operation+"/category").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+operation+"/category").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/"+operation).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"legacy\"}")).andExpect(status().isNoContent());
        String update="{\"action\":\"CATEGORY_RENAME\",\"categoryId\":\""+operation+"\",\"revision\":0,\"name\":\"synthetic changed\",\"parentId\":null}";
        mvc.perform(put("/api/ledger-operations/"+rename+"/category-reservation").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+rename+"/category").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isConflict());
        mvc.perform(get("/api/ledger-operations/"+rename+"/category-reservation").with(user(bob))).andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(1L,jdbc.queryForObject("SELECT revision FROM manual_categories WHERE owner_id=? AND id=?",Long.class,alice,operation));
    }

    @Test
    void budgetWriteRollsBackWhenReceiptFails() throws Exception {
        UUID category=UUID.randomUUID(), operation=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        var payload=new BudgetOperationService.Input("2026-12",category,200L,null); budgetOperations.reserve(operation,payload,()->alice);
        jdbc.execute("CREATE FUNCTION synthetic_budget_receipt_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic'; END $$");
        jdbc.execute("CREATE TRIGGER synthetic_budget_receipt_failure BEFORE INSERT ON ledger_operations FOR EACH ROW EXECUTE FUNCTION synthetic_budget_receipt_failure()");
        try {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class,()->budgetOperations.apply(operation,payload,()->alice));
            org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM monthly_category_budgets WHERE owner_id=? AND category_id=?",Integer.class,alice,category));
            org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?",Integer.class,alice,operation));
        } finally {jdbc.execute("DROP TRIGGER synthetic_budget_receipt_failure ON ledger_operations");jdbc.execute("DROP FUNCTION synthetic_budget_receipt_failure()");}
    }

    @Test
    void durableAndLegacyBudgetUpdatesCompeteOnSameRevision() throws Exception {
        UUID category=UUID.randomUUID(), operation=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        budgets.save("2026-12",category,new BudgetController.BudgetInput(100L,null),()->alice);
        var payload=new BudgetOperationService.Input("2026-12",category,200L,0L); budgetOperations.reserve(operation,payload,()->alice);
        var start=new java.util.concurrent.CountDownLatch(1); var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var durable=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try {budgetOperations.apply(operation,payload,()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            var legacy=pool.submit((java.util.concurrent.Callable<Integer>)()->{start.await();try {budgets.save("2026-12",category,new BudgetController.BudgetInput(300L,0L),()->alice);return 204;}catch(org.springframework.web.server.ResponseStatusException e){return e.getStatusCode().value();}});
            start.countDown(); org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204,409),java.util.Set.of(durable.get(),legacy.get()));
            org.junit.jupiter.api.Assertions.assertEquals(1L,jdbc.queryForObject("SELECT revision FROM monthly_category_budgets WHERE owner_id=? AND category_id=?",Long.class,alice,category));
        } finally {pool.shutdownNow();}
    }

    @Test
    void canceledBudgetCannotBeReservedOrAppliedLate() throws Exception {
        UUID category=UUID.randomUUID(), operation=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        var payload=new BudgetOperationService.Input("2026-12",category,0L,null);
        budgetOperations.reserve(operation,payload,()->alice);
        ledgerOperations.cancel(operation,()->alice);
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?",Integer.class,alice,operation));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->budgetOperations.reserve(operation,payload,()->alice));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->budgetOperations.apply(operation,payload,()->alice));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM monthly_category_budgets WHERE owner_id=? AND category_id=?",Integer.class,alice,category));
    }
    @Test
    void reservationAndCancellationRaceNeverAppliesBudget() throws Exception {
        UUID category=UUID.randomUUID(), operation=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)",alice,category,"synthetic");
        var payload=new BudgetOperationService.Input("2026-12",category,0L,null);
        var start=new java.util.concurrent.CountDownLatch(1); var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var reserve=pool.submit(()->{start.await();try {budgetOperations.reserve(operation,payload,()->alice);}catch(org.springframework.web.server.ResponseStatusException ignored){} return null;});
            var cancel=pool.submit(()->{start.await();ledgerOperations.cancel(operation,()->alice);return null;});
            start.countDown(); reserve.get(); cancel.get();
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->budgetOperations.apply(operation,payload,()->alice));
            org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM monthly_category_budgets WHERE owner_id=? AND category_id=?",Integer.class,alice,category));
        } finally {pool.shutdownNow();}
    }

    @Test
    void durableBudgetRetriesAndPreservesTombstoneRevision() throws Exception {
        UUID category=UUID.randomUUID(), op=UUID.randomUUID(), remove=UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories(owner_id,id,name) VALUES (?,?,?)", alice,category,"synthetic");
        String body="{\"month\":\"2026-12\",\"categoryId\":\""+category+"\",\"amountMinor\":0,\"revision\":null}";
        mvc.perform(put("/api/ledger-operations/"+op+"/budget-reservation").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(get("/api/ledger-operations/"+op+"/budget-reservation").with(user(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/api/ledger-operations/"+op+"/budget-reservation").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.amountMinor").value(0));
        mvc.perform(put("/api/ledger-operations/"+op+"/budget").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?",Integer.class,alice,op));
        mvc.perform(put("/api/ledger-operations/"+op+"/budget-reservation").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+op+"/budget").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+op+"/budget").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace(":0,", ":1,"))).andExpect(status().isConflict());
        String deleteBody="{\"month\":\"2026-12\",\"categoryId\":\""+category+"\",\"amountMinor\":null,\"revision\":0}";
        mvc.perform(put("/api/ledger-operations/"+remove+"/budget-reservation").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(deleteBody)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/"+remove+"/budget").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(deleteBody)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT amount_minor FROM monthly_category_budgets WHERE owner_id=? AND category_id=?", Long.class, alice,category));
        org.junit.jupiter.api.Assertions.assertEquals(1L,jdbc.queryForObject("SELECT revision FROM monthly_category_budgets WHERE owner_id=? AND category_id=?",Long.class,alice,category));
        mvc.perform(put("/api/ledger-operations/"+UUID.randomUUID()+"/budget-reservation").with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put("/api/ledger-operations/"+UUID.randomUUID()+"/budget").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }

    @Test
    void goalHistoryPagesByRevisionAndIsOwnerScoped() throws Exception {
        UUID goal = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_goals(owner_id,id,name,target_minor) VALUES (?,?,?,?)", alice, goal, "synthetic", 9007199254740993L);
        jdbc.update("INSERT INTO manual_goal_history(owner_id,goal_id,revision,name,target_minor,progress_minor,progress_date,archived,recorded_at) SELECT ?, ?, n, 'synthetic', 9007199254740993, CASE WHEN n=0 THEN NULL ELSE 0 END, CASE WHEN n=0 THEN NULL ELSE DATE '2026-12-05' END, n%2=0, TIMESTAMPTZ '2026-12-05 12:00:00+00' FROM generate_series(0,24) n", alice, goal);
        mvc.perform(get("/api/goals/" + goal + "/history").with(user(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/api/goals/" + goal + "/history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/goals/" + goal + "/history").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(20)).andExpect(jsonPath("$.items[0].revision").value("24")).andExpect(jsonPath("$.items[0].targetMinor").value("9007199254740993")).andExpect(jsonPath("$.items[0].recordedAt").value("2026-12-05T12:00:00Z")).andExpect(jsonPath("$.nextBefore").value("5"));
        jdbc.update("INSERT INTO manual_goal_history(owner_id,goal_id,revision,name,target_minor,archived) VALUES (?,?,25,'synthetic new',1,false)", alice, goal);
        mvc.perform(get("/api/goals/" + goal + "/history?before=5").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(5)).andExpect(jsonPath("$.items[4].revision").value("0")).andExpect(jsonPath("$.items[4].progressMinor").doesNotExist()).andExpect(jsonPath("$.nextBefore").doesNotExist());
        mvc.perform(get("/api/goals/" + goal + "/history?before=-1").with(user(alice))).andExpect(status().isBadRequest());
    }

    @Test
    void cancellationAndLateGoalCreateAreSerialized() throws Exception {
        UUID operation = UUID.randomUUID();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var create = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { goalService.apply(operation, new GoalOperationService.Input("GOAL_CREATE", null, null, "synthetic", 100, null, null, null, false), () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException e) { return e.getStatusCode().value(); } });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException e) { return e.getStatusCode().value(); } });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(create.get(), cancel.get()));
            String status = jdbc.queryForObject("SELECT status FROM ledger_operations WHERE owner_id=? AND id=?", String.class, alice, operation);
            assert status != null;
            org.junit.jupiter.api.Assertions.assertEquals(status.equals("APPLIED") ? 1 : 0, jdbc.queryForObject("SELECT count(*) FROM manual_goals WHERE owner_id=? AND id=?", Integer.class, alice, operation));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void competingGoalUpdatesCannotLoseARevision() throws Exception {
        UUID id = UUID.randomUUID();
        var create = new GoalOperationService.Input("GOAL_CREATE", null, null, "synthetic", 100, null, null, null, false);
        goalService.apply(id, create, () -> alice);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> write = () -> {
                start.await();
                try { goalService.apply(UUID.randomUUID(), new GoalOperationService.Input("GOAL_UPDATE", id, 0L, "synthetic edit", 200, null, 0L, java.time.LocalDate.of(2026, 1, 1), false), () -> alice); return 204; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            };
            var a = pool.submit(write); var b = pool.submit(write); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204,409), java.util.Set.of(a.get(),b.get()));
            org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM manual_goal_history WHERE owner_id=? AND goal_id=?", Integer.class, alice, id));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void goalCreateUpdateRetryAndOwnerIsolation() throws Exception {
        UUID id = UUID.randomUUID(), update = UUID.randomUUID();
        String create = "{\"action\":\"GOAL_CREATE\",\"name\":\"synthetic\",\"targetMinor\":\"9007199254740993\",\"deadline\":null,\"progressMinor\":null,\"progressDate\":null,\"archived\":false}";
        String edit = "{\"action\":\"GOAL_UPDATE\",\"goalId\":\"" + id + "\",\"revision\":\"0\",\"name\":\"synthetic updated\",\"targetMinor\":\"9007199254740993\",\"deadline\":null,\"progressMinor\":\"0\",\"progressDate\":\"2026-12-05\",\"archived\":true}";
        mvc.perform(put("/api/ledger-operations/" + id + "/goal").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isForbidden());
        mvc.perform(put("/api/ledger-operations/" + id + "/goal-commitment?createKey=true").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isOk()).andExpect(jsonPath("$.commitment").isString());
        UUID canceled = UUID.randomUUID();
        mvc.perform(put("/api/ledger-operations/" + canceled + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + canceled + "/goal").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isConflict());
        mvc.perform(put("/api/ledger-operations/" + id + "/goal").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + id + "/goal").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + update + "/goal").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/goal").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isConflict());
        mvc.perform(get("/api/goals").with(user(bob))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/goals").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$[0].targetMinor").value("9007199254740993")).andExpect(jsonPath("$[0].progressMinor").value("0"));
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM manual_goal_history WHERE owner_id = ? AND goal_id = ?", Integer.class, alice, id));
    }

    private static JdbcTemplate countingJdbc(java.sql.Connection database, java.util.concurrent.atomic.AtomicInteger statements) {
        var counted = (java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(
                java.sql.Connection.class.getClassLoader(), new Class<?>[]{java.sql.Connection.class}, (proxy, method, args) -> {
                    if (java.util.Set.of("prepareStatement", "createStatement", "prepareCall").contains(method.getName())) statements.incrementAndGet();
                    try { return method.invoke(database, args); }
                    catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
                });
        var source = new org.springframework.jdbc.datasource.SingleConnectionDataSource(counted, true);
        return new JdbcTemplate(source);
    }

    @Test
    void evolutionUsesOneQueryAndMatchesPreviousMonthlyCalculations() throws Exception {
        var start = java.time.YearMonth.of(2026, 1);
        var purchase = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES "
                + "(?, ?, '2026-01-01', 'synthetic', 100, 'CARD_PURCHASE'), "
                + "(?, ?, '2026-01-31', 'synthetic', 200, 'INCOME'), "
                + "(?, ?, '2026-02-01', 'synthetic', 30, 'OWN_TRANSFER'), "
                + "(?, ?, '2026-03-01', 'synthetic', 900, 'EXPENSE'), "
                + "(?, ?, '2026-04-01', 'synthetic', 800, 'EXPENSE'), "
                + "(?, ?, '2025-12-31', 'synthetic', 90, 'EXPENSE'), "
                + "(?, ?, '2026-12-31', 'synthetic', 45, 'INCOME'), "
                + "(?, ?, '2027-01-01', 'synthetic', 321, 'INCOME')",
                purchase, alice, UUID.randomUUID(), alice, UUID.randomUUID(), alice,
                UUID.randomUUID(), bob, UUID.randomUUID(), alice,
                UUID.randomUUID(), alice, UUID.randomUUID(), alice, UUID.randomUUID(), alice);
        jdbc.update("UPDATE manual_transactions SET deleted_at = now() WHERE owner_id = ? AND occurred_on = '2026-04-01'", alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", purchase, 0L,
                java.time.LocalDate.of(2026, 3, 1), 60L, null), () -> alice);
        UUID voided = UUID.randomUUID();
        refundService.apply(voided, new RefundService.Input("REFUND_CREATE", purchase, 0L,
                java.time.LocalDate.of(2026, 4, 1), 40L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, voided), () -> alice);

        var statements = new java.util.concurrent.atomic.AtomicInteger();
        try (var database = jdbc.getDataSource().getConnection()) {
            var repository = new LedgerRepository(countingJdbc(database, statements));
            var service = new MonthlyEvolutionService(repository);
            var one = service.report(alice, start, start);
            assertEquals(1, statements.getAndSet(0));
            var report = service.report(alice, start, start.plusMonths(11));
            assertEquals(1, statements.getAndSet(0));
            assertEquals(1, one.months().size());
            assertEquals(12, report.months().size());
            assertEquals(one.months().get(0), report.months().get(0));
            assertEquals("45", report.months().get(11).incomeMinor());
            var brl = java.util.Currency.getInstance("BRL");
            for (int i = 0; i < 12; i++) {
                var month = start.plusMonths(i);
                var entries = repository.findMonth(alice, month);
                var refunds = repository.findRefunds(alice, month).stream().filter(r -> !r.voided()).toList();
                var totals = br.com.acompanhamento.domain.MonthlyTotals.calculateWithRefunds(month, brl,
                        entries.stream().map(e -> new Transaction(e.date(), e.amountMinor(), brl, e.kind(), Transaction.Status.CONFIRMED)).toList(),
                        refunds.stream().map(LedgerRepository.Refund::amountMinor).toList());
                var actual = report.months().get(i);
                assertEquals(!entries.isEmpty() || !refunds.isEmpty(), actual.hasRecords());
                assertEquals(actual.hasRecords() ? Long.toString(totals.expensesMinor()) : null, actual.expensesMinor());
                assertEquals(actual.hasRecords() ? Long.toString(totals.incomeMinor()) : null, actual.incomeMinor());
            }
            assertEquals(24, statements.get());
            assertEquals("-60", report.months().get(2).expensesMinor());
            assertEquals(false, report.months().get(3).hasRecords());
            assertEquals("900", new MonthlyEvolutionService(repository).report(bob, start, start.plusMonths(2)).months().get(2).expensesMinor());
        }
    }

    @Test
    void monthlyEvolutionDistinguishesAbsentZeroAndRefundOnlyMonths() throws Exception {
        mvc.perform(get("/api/evolution?start=2026-01&end=2026-04")).andExpect(status().isUnauthorized());
        UUID purchase = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-15', 'synthetic', 100, 'EXPENSE'), (?, ?, '2026-01-02', 'synthetic income', 200, 'INCOME'), (?, ?, '2026-02-01', 'synthetic expense', 30, 'EXPENSE'), (?, ?, '2026-03-01', 'synthetic payment', 500, 'INVOICE_PAYMENT'), (?, ?, '2026-03-02', 'synthetic transfer', 50, 'OWN_TRANSFER')", purchase, alice, UUID.randomUUID(), alice, UUID.randomUUID(), alice, UUID.randomUUID(), alice, UUID.randomUUID(), alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 2, 2), 60L, null), () -> alice);
        UUID voided = UUID.randomUUID(); refundService.apply(voided, new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 4, 1), 40L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, voided), () -> alice);
        mvc.perform(get("/api/evolution?start=2026-01&end=2026-04").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("BRL")).andExpect(jsonPath("$.months[0].expensesMinor").value("100")).andExpect(jsonPath("$.months[0].incomeMinor").value("200")).andExpect(jsonPath("$.months[1].expensesMinor").value("-30")).andExpect(jsonPath("$.months[1].incomeMinor").value("0")).andExpect(jsonPath("$.months[2].hasRecords").value(true)).andExpect(jsonPath("$.months[2].expensesMinor").value("0")).andExpect(jsonPath("$.months[3].hasRecords").value(false)).andExpect(jsonPath("$.months[3].expensesMinor").doesNotExist());
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var history = mapper.readTree(mvc.perform(get("/api/evolution?start=2026-01&end=2026-03").with(user(alice))).andReturn().getResponse().getContentAsString()).get("months");
        for (int i = 0; i < history.size(); i++) {
            var month = history.get(i);
            var summary = mapper.readTree(mvc.perform(get("/api/transactions?month=" + month.get("month").asText()).with(user(alice))).andReturn().getResponse().getContentAsString());
            org.junit.jupiter.api.Assertions.assertEquals(summary.get("expensesMinor").asText(), month.get("expensesMinor").asText());
            org.junit.jupiter.api.Assertions.assertEquals(summary.get("incomeMinor").asText(), month.get("incomeMinor").asText());
        }
        mvc.perform(get("/api/evolution?start=2026-01&end=2026-04").with(user(bob))).andExpect(jsonPath("$.months[0].hasRecords").value(false));
        mvc.perform(get("/api/evolution?start=2026-01&end=2027-01").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/evolution?start=2026-2&end=2026-03").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/evolution?start=9998-12&end=9998-12").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.months[0].month").value("9998-12"));
        UUID sameMonth = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-05-01', 'synthetic', 100, 'EXPENSE')", sameMonth, alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", sameMonth, 0L, java.time.LocalDate.of(2026, 5, 2), 100L, null), () -> alice);
        mvc.perform(get("/api/evolution?start=2026-05&end=2026-05").with(user(alice))).andExpect(jsonPath("$.months[0].hasRecords").value(true)).andExpect(jsonPath("$.months[0].expensesMinor").value("0"));
    }

    @Test
    void evolutionReturnsExactLargeCentStringsAndValidatesBoundaries() throws Exception {
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) SELECT md5('evolution-large-' || i)::uuid, ?, '2026-01-01', 'synthetic', 99999999999, 'EXPENSE' FROM generate_series(1, 90073) i", alice);
        mvc.perform(get("/api/evolution?start=2026-01&end=2026-01").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.months[0].expensesMinor").value("9007299999909927"));
        mvc.perform(get("/api/evolution?start=0001-01&end=0001-02").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.months[0].month").value("0001-01"));
        mvc.perform(get("/api/evolution?start=2026-12&end=2027-01").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.months[1].month").value("2027-01"));
        mvc.perform(get("/api/evolution?start=2026-02&end=2026-01").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/evolution?start=0000-12&end=0001-01").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/evolution?start=9999-01&end=9999-01").with(user(alice))).andExpect(status().isBadRequest());
    }

    @Test
    void evolutionKeepsOneSnapshotWhileAnotherSessionAddsMovement() {
        var template = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        template.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        template.setReadOnly(true);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            template.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice);
                try {
                    pool.submit(() -> jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-06-01', 'synthetic', 100, 'EXPENSE')", UUID.randomUUID(), alice)).get();
                } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
                catch (java.util.concurrent.ExecutionException error) { throw new IllegalStateException(error); }
                var report = evolutionService.report(alice, java.time.YearMonth.of(2026, 5), java.time.YearMonth.of(2026, 6));
                org.junit.jupiter.api.Assertions.assertFalse(report.months().get(1).hasRecords());
            });
            var later = evolutionService.report(alice, java.time.YearMonth.of(2026, 5), java.time.YearMonth.of(2026, 6));
            org.junit.jupiter.api.Assertions.assertEquals("100", later.months().get(1).expensesMinor());
        } finally { pool.shutdownNow(); }
    }

    @Test
    void refundsAreExplicitBoundedAndReduceTheirOwnMonthWithoutIncome() throws Exception {
        UUID purchase = UUID.randomUUID(), category = UUID.randomUUID(), refund = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, category_id) VALUES (?, ?, '2026-01-15', 'synthetic', 100, 'CARD_PURCHASE', ?)", purchase, alice, category);
        String endpoint = "/api/ledger-operations/" + refund + "/refund";
        String body = "{\"action\":\"REFUND_CREATE\",\"originalId\":\"" + purchase + "\",\"revision\":0,\"date\":\"2026-02-01\",\"amountMinor\":60}";
        mvc.perform(put(endpoint).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(endpoint).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/refund").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(get("/api/transactions?month=2026-02").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.expensesMinor").value(-60)).andExpect(jsonPath("$.incomeMinor").value(0)).andExpect(jsonPath("$.expensesByCategory[0].amountMinor").value(-60)).andExpect(jsonPath("$.refunds[0].amountMinor").value(60));
        mvc.perform(get("/api/transactions?month=2026-01").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(100)).andExpect(jsonPath("$.refunds.length()").value(0));
        mvc.perform(get("/api/transactions?month=2026-02").with(user(bob))).andExpect(jsonPath("$.expensesMinor").value(0)).andExpect(jsonPath("$.refunds.length()").value(0));
        mvc.perform(delete("/api/transactions/" + purchase).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        String undo = "{\"action\":\"REFUND_DELETE\",\"refundId\":\"" + refund + "\"}";
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/refund").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(undo)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(ledger.update(purchase, alice, 0, java.time.LocalDate.of(2026, 1, 16), "changed", 150, Transaction.Kind.CARD_PURCHASE));
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(purchase, alice));
        mvc.perform(get("/api/transactions?month=2026-02").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(0)).andExpect(jsonPath("$.refunds[0].voided").value(true)).andExpect(jsonPath("$.refunds[0].originalDescription").value("synthetic")).andExpect(jsonPath("$.refunds[0].originalAmountMinor").value(100));
    }

    @Test
    void concurrentPartialRefundsCannotExceedOriginal() throws Exception {
        UUID purchase = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", purchase, alice);
        var input = new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 2, 1), 60L, null);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { start.await(); try { refundService.apply(UUID.randomUUID(), input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            var b = pool.submit(() -> { start.await(); try { refundService.apply(UUID.randomUUID(), input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            start.countDown(); org.junit.jupiter.api.Assertions.assertNotEquals(a.get(), b.get());
            org.junit.jupiter.api.Assertions.assertEquals(60L, jdbc.queryForObject("SELECT COALESCE(SUM(amount_minor),0)::bigint FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL", Long.class, alice, purchase));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void refundCreationAndCancellationHaveOneWinner() throws Exception {
        UUID purchase = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", purchase, alice);
        var input = new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 2, 1), 60L, null);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var write = pool.submit(() -> { start.await(); try { refundService.apply(operation, input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            var cancel = pool.submit(() -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            start.countDown(); boolean applied = write.get(), canceled = cancel.get();
            org.junit.jupiter.api.Assertions.assertNotEquals(applied, canceled);
            org.junit.jupiter.api.Assertions.assertEquals(applied ? 1L : 0L, jdbc.queryForObject("SELECT count(*) FROM manual_refunds WHERE owner_id = ?", Long.class, alice));
            if (canceled) org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> refundService.apply(operation, input, () -> alice));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void refundReceiptFailureRollsBackCreationAndRemoval() {
        UUID purchase = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", purchase, alice);
        String fn = "synthetic_fail_" + UUID.randomUUID().toString().replace("-", ""), trigger = "synthetic_trigger_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE FUNCTION " + fn + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.id = '" + operation + "'::uuid THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON ledger_operations FOR EACH ROW EXECUTE FUNCTION " + fn + "()");
        try {
            var input = new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 2, 1), 60L, null);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> refundService.apply(operation, input, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_refunds WHERE owner_id = ?", Long.class, alice));
            UUID id = UUID.randomUUID(); refundService.apply(id, input, () -> alice);
            var undo = new RefundService.Input("REFUND_DELETE", null, null, null, null, id);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> refundService.apply(operation, undo, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_refunds WHERE owner_id = ? AND voided_at IS NULL", Long.class, alice));
        } finally { jdbc.execute("DROP TRIGGER " + trigger + " ON ledger_operations"); jdbc.execute("DROP FUNCTION " + fn + "()"); }
    }

    @Test
    void refundAndOriginalMutationsSerialize() throws Exception {
        for (String change : new String[] {"DELETE", "EDIT", "ACCOUNT", "CATEGORY"}) {
            UUID original = UUID.randomUUID(), account = UUID.randomUUID(), category = UUID.randomUUID();
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT')", account, alice, account.toString());
            jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, ?)", category, alice, category.toString());
            jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", original, alice);
            var input = new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 2, 1), 60L, null);
            var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var refund = pool.submit(() -> { start.await(); try { refundService.apply(UUID.randomUUID(), input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                var mutate = pool.submit(() -> { start.await(); try {
                    switch (change) {
                        case "DELETE" -> ledger.delete(original, alice);
                        case "EDIT" -> ledger.update(original, alice, 0, java.time.LocalDate.of(2026, 1, 1), "changed", 99, Transaction.Kind.EXPENSE);
                        case "ACCOUNT" -> accounts.assign(original, new AccountController.Assignment(account, 0L), () -> alice);
                        default -> categories.assign(original, new CategoryController.Assignment(category, 0L), () -> alice);
                    }
                    return true;
                } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                start.countDown(); org.junit.jupiter.api.Assertions.assertNotEquals(refund.get(), mutate.get());
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void refundRemovalDoesNotUndoALaterRefund() {
        UUID original = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", original, alice);
        var create = new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 2, 1), 60L, null);
        refundService.apply(first, create, () -> alice);
        var undo = new RefundService.Input("REFUND_DELETE", null, null, null, null, first);
        UUID undoOperation = UUID.randomUUID(); refundService.apply(undoOperation, undo, () -> alice);
        refundService.apply(second, create, () -> alice);
        refundService.apply(undoOperation, undo, () -> alice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> refundService.apply(UUID.randomUUID(), undo, () -> alice));
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_refunds WHERE owner_id = ? AND id = ? AND voided_at IS NULL", Long.class, alice, second));
    }

    @Test
    void refundDoesNotRewriteInstallmentInvoiceOrPayment() throws Exception {
        UUID purchase = UUID.randomUUID(), plan = UUID.randomUUID(), card = UUID.randomUUID(), invoice = UUID.randomUUID(), payment = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic purchase', 100, 'CARD_PURCHASE'), (?, ?, '2026-02-01', 'synthetic payment', 60, 'INVOICE_PAYMENT')", purchase, alice, payment, alice);
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, '2026-01-01')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO installment_links (id, owner_id, plan_id, part_number, manual_transaction_id, transaction_revision) VALUES (?, ?, ?, 1, ?, 0)", UUID.randomUUID(), alice, plan, purchase);
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES (?, ?, ?, '2026-01-01', '2026-01-31', '2026-02-10', 150)", invoice, alice, card);
        jdbc.update("INSERT INTO manual_invoice_items (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, 0)", UUID.randomUUID(), alice, invoice, purchase);
        jdbc.update("INSERT INTO manual_invoice_payments (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, 0)", UUID.randomUUID(), alice, invoice, payment);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", purchase, 0L, java.time.LocalDate.of(2026, 2, 2), 40L, null), () -> alice);
        mvc.perform(get("/api/transactions?month=2026-02").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(-40)).andExpect(jsonPath("$.incomeMinor").value(0));
        org.junit.jupiter.api.Assertions.assertEquals(150L, jdbc.queryForObject("SELECT total_minor FROM manual_invoices WHERE owner_id = ? AND id = ?", Long.class, alice, invoice));
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM installment_links WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_invoice_items WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_invoice_payments WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
    }

    @Test
    void refundCategoryAndBudgetRemainConsistentWithMixedMonthlyExpenses() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), original = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic a'), (?, ?, 'synthetic b')", a, alice, b, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, category_id) VALUES (?, ?, '2026-01-01', 'original', 100, 'EXPENSE', ?), (?, ?, '2026-02-01', 'other', 30, 'EXPENSE', ?)", original, alice, a, UUID.randomUUID(), alice, b);
        jdbc.update("INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) VALUES (?, ?, '2026-02-01', 0)", alice, a);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 2, 2), 60L, null), () -> alice);
        mvc.perform(get("/api/transactions?month=2026-02").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(-30)).andExpect(jsonPath("$.expensesByCategory[0].amountMinor").value(30)).andExpect(jsonPath("$.expensesByCategory[1].amountMinor").value(-60)).andExpect(jsonPath("$.budgets[0].amountMinor").value(0));
    }

    @Test
    void partialRefundsCanReachButNotExceedOriginalAndUndoFreesCapacity() throws Exception {
        UUID original = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", original, alice);
        var part60 = new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 1, 2), 60L, null);
        var part40 = new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 1, 3), 40L, null);
        refundService.apply(first, part60, () -> alice); refundService.apply(second, part40, () -> alice);
        mvc.perform(get("/api/transactions?month=2026-01").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(0)).andExpect(jsonPath("$.expensesByCategory.length()").value(0)).andExpect(jsonPath("$.refunds.length()").value(2));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> refundService.apply(UUID.randomUUID(), part40, () -> alice));
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, first), () -> alice);
        refundService.apply(UUID.randomUUID(), part60, () -> alice);
        org.junit.jupiter.api.Assertions.assertEquals(100L, jdbc.queryForObject("SELECT COALESCE(SUM(amount_minor),0)::bigint FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL", Long.class, alice, original));
    }

    @Test
    void refundHistoryKeepsCategoryEvenAfterUndoAndUnassign() throws Exception {
        UUID category = UUID.randomUUID(), original = UUID.randomUUID(), refund = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, category_id) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE', ?)", original, alice, category);
        refundService.apply(refund, new RefundService.Input("REFUND_CREATE", original, 0L, java.time.LocalDate.of(2026, 1, 2), 60L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, refund), () -> alice);
        mvc.perform(put("/api/categories/transaction/" + original).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":null,\"revision\":0}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/categories/" + category).with(user(alice)).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void refundRejectsInvalidDataAndProtectsOriginalAssociations() throws Exception {
        UUID purchase = UUID.randomUUID(), account = UUID.randomUUID(), refund = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-15', 'synthetic', 100, 'EXPENSE')", purchase, alice);
        String body = "{\"action\":\"REFUND_CREATE\",\"originalId\":\"" + purchase + "\",\"revision\":0,\"date\":\"2026-02-01\",\"amountMinor\":60}";
        String endpoint = "/api/ledger-operations/" + refund + "/refund";
        for (String bad : new String[] {body.replace("\"amountMinor\":60", "\"amountMinor\":1.5"), body.replace("\"amountMinor\":60", "\"amountMinor\":0"), body.replace("2026-02-01", "2026-02-31"), body.replace("\"revision\":0", "\"revision\":0,\"revision\":1")}) mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("2026-02-01", "2026-01-01"))).andExpect(status().isConflict());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("60", "61"))).andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/transaction/" + purchase).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":\"" + account + "\",\"revision\":0}")).andExpect(status().isConflict());
        mvc.perform(put("/api/categories/transaction/" + purchase).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":null,\"revision\":0}")).andExpect(status().isConflict());
    }

    @Test
    void refundCommitmentUsesSeparateDomainAndPreservesOwnerIsolation() throws Exception {
        UUID operation = UUID.randomUUID(), original = UUID.randomUUID();
        String refund = "{\"action\":\"REFUND_CREATE\",\"originalId\":\"" + original + "\",\"revision\":0,\"date\":\"2026-02-01\",\"amountMinor\":60}";
        String account = "{\"action\":\"ACCOUNT_CREATE\",\"name\":\"synthetic\",\"kind\":\"ACCOUNT\"}";
        String prefix = "/api/ledger-operations/" + operation;
        mvc.perform(put(prefix + "/refund-commitment?createKey=true").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(refund)).andExpect(status().isForbidden());
        String first = mvc.perform(put(prefix + "/refund-commitment?createKey=true").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(refund)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String repeat = mvc.perform(put(prefix + "/refund-commitment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(refund)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String changed = mvc.perform(put(prefix + "/refund-commitment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(refund.replace("60", "61"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String accountHash = mvc.perform(put(prefix + "/account-commitment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(account)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(first, repeat); org.junit.jupiter.api.Assertions.assertNotEquals(first, changed); org.junit.jupiter.api.Assertions.assertNotEquals(first, accountHash);
        byte[] same = "synthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String accountDomain = accountCommitmentService.commitment(alice, operation, same, false);
        String refundDomain = accountCommitmentService.refundCommitment(alice, operation, same, false);
        org.junit.jupiter.api.Assertions.assertEquals(accountDomain.substring(0, 32), refundDomain.substring(0, 32));
        org.junit.jupiter.api.Assertions.assertNotEquals(accountDomain, refundDomain);
        mvc.perform(put(prefix + "/refund-commitment").with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(refund)).andExpect(status().isConflict());
        mvc.perform(put(prefix + "/refund-commitment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void durableAccountOperationsPreserveReceiptsAndRejectStaleWrites() throws Exception {
        UUID create = UUID.randomUUID(), edit = UUID.randomUUID(), balance = UUID.randomUUID(), delete = UUID.randomUUID();
        String base = "/api/ledger-operations/";
        String body = "{\"action\":\"ACCOUNT_CREATE\",\"name\":\"synthetic\",\"kind\":\"ACCOUNT\"}";
        mvc.perform(put(base + create + "/account").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(base + create + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(base + create + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(base + create + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("synthetic", "different"))).andExpect(status().isConflict());
        mvc.perform(get(base + create).with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.action").value("ACCOUNT_CREATE"));
        mvc.perform(get(base + create).with(user(bob))).andExpect(status().isNotFound());
        String editBody = "{\"action\":\"ACCOUNT_EDIT\",\"accountId\":\"" + create + "\",\"revision\":0,\"name\":\"changed\",\"kind\":\"WALLET\"}";
        mvc.perform(put(base + edit + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(editBody)).andExpect(status().isNoContent());
        mvc.perform(put(base + UUID.randomUUID() + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(editBody)).andExpect(status().isConflict());
        String balanceBody = "{\"action\":\"ACCOUNT_BALANCE\",\"accountId\":\"" + create + "\",\"revision\":0,\"amountMinor\":0,\"date\":\"2026-01-01\"}";
        for (String invalid : new String[] {balanceBody.replace("\"amountMinor\":0", "\"amountMinor\":1.5"), balanceBody.replace("\"amountMinor\":0", "\"amountMinor\":\"1\""), balanceBody.replace("\"amountMinor\":0,", ""), balanceBody.replace("2026-01-01", "2026-02-31"), balanceBody.replace("\"revision\":0", "\"revision\":0,\"revision\":1"), balanceBody.replace("\"amountMinor\":0", "\"amountMinor\":100000000000")}) {
            mvc.perform(put(base + UUID.randomUUID() + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(put(base + balance + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(balanceBody)).andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceMinor").value(0)).andExpect(jsonPath("$[0].metadataRevision").value(1));
        String deleteBody = "{\"action\":\"ACCOUNT_DELETE\",\"accountId\":\"" + create + "\",\"revision\":1,\"balanceRevision\":0}";
        mvc.perform(put(base + delete + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(deleteBody)).andExpect(status().isConflict());
        mvc.perform(put(base + delete + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(deleteBody.replace("balanceRevision\":0", "balanceRevision\":1"))).andExpect(status().isNoContent());
        mvc.perform(get(base + delete).with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.action").value("ACCOUNT_DELETE"));
    }

    @Test
    void durableBalancesPreserveNullNegativeAndLegacyChanges() throws Exception {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        String base = "/api/ledger-operations/";
        String negative = "{\"action\":\"ACCOUNT_BALANCE\",\"accountId\":\"" + account + "\",\"revision\":0,\"amountMinor\":-99999999999,\"date\":\"2026-01-01\"}";
        mvc.perform(put(base + UUID.randomUUID() + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(negative)).andExpect(status().isNoContent());
        String remove = "{\"action\":\"ACCOUNT_BALANCE\",\"accountId\":\"" + account + "\",\"revision\":1,\"amountMinor\":null,\"date\":null}";
        mvc.perform(put(base + UUID.randomUUID() + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(remove)).andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN")).andExpect(jsonPath("$[0].balanceRevision").value(2));
        mvc.perform(put("/api/accounts/" + account).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"legacy\",\"kind\":\"ACCOUNT\"}")).andExpect(status().isNoContent());
        String old = "{\"action\":\"ACCOUNT_EDIT\",\"accountId\":\"" + account + "\",\"revision\":0,\"name\":\"new\",\"kind\":\"ACCOUNT\"}";
        mvc.perform(put(base + UUID.randomUUID() + "/account").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(old)).andExpect(status().isConflict());
    }

    @Test
    void accountOperationReadsBoundedBodyOutsideTransaction() throws Exception {
        byte[] body = "{\"action\":\"ACCOUNT_CREATE\",\"name\":\"synthetic\",\"kind\":\"ACCOUNT\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var active = new java.util.concurrent.atomic.AtomicBoolean();
        var stream = new jakarta.servlet.ServletInputStream() {
            private final java.io.ByteArrayInputStream source = new java.io.ByteArrayInputStream(body);
            @Override public boolean isFinished() { return source.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(jakarta.servlet.ReadListener listener) { }
            @Override public int read() { if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) active.set(true); return source.read(); }
        };
        var request = org.mockito.Mockito.mock(jakarta.servlet.http.HttpServletRequest.class);
        org.mockito.Mockito.when(request.getContentLengthLong()).thenReturn(-1L);
        org.mockito.Mockito.when(request.getInputStream()).thenReturn(stream);
        accountOperations.apply(UUID.randomUUID(), request, () -> alice);
        org.junit.jupiter.api.Assertions.assertFalse(active.get());
        var oversized = new org.springframework.mock.web.MockHttpServletRequest() { @Override public long getContentLengthLong() { return -1; } };
        oversized.setContent(new byte[4097]);
        var error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> accountOperations.apply(UUID.randomUUID(), oversized, () -> alice));
        org.junit.jupiter.api.Assertions.assertEquals(413, error.getStatusCode().value());
    }

    @Test
    void accountCommitmentReadsBodyBeforeTransaction() throws Exception {
        byte[] body = "{\"action\":\"ACCOUNT_CREATE\",\"name\":\"synthetic\",\"kind\":\"ACCOUNT\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var active = new java.util.concurrent.atomic.AtomicBoolean();
        var stream = new jakarta.servlet.ServletInputStream() {
            private final java.io.ByteArrayInputStream source = new java.io.ByteArrayInputStream(body);
            @Override public boolean isFinished() { return source.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(jakarta.servlet.ReadListener listener) { }
            @Override public int read() { if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) active.set(true); return source.read(); }
        };
        var request = org.mockito.Mockito.mock(jakarta.servlet.http.HttpServletRequest.class);
        org.mockito.Mockito.when(request.getContentLengthLong()).thenReturn(-1L);
        org.mockito.Mockito.when(request.getInputStream()).thenReturn(stream);
        org.junit.jupiter.api.Assertions.assertEquals(96, accountCommitments.commitment(UUID.randomUUID(), true, request, () -> alice).commitment().length());
        org.junit.jupiter.api.Assertions.assertFalse(active.get());
    }

    @Test
    void accountCommitmentIsKeyedOwnerScopedAndNeverRegeneratesForRetry() throws Exception {
        UUID id = UUID.randomUUID(); String body = "{\"action\":\"ACCOUNT_CREATE\",\"name\":\"synthetic\",\"kind\":\"ACCOUNT\"}";
        String endpoint = "/api/ledger-operations/" + id + "/account-commitment";
        mvc.perform(put(endpoint + "?createKey=true").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        String first = mvc.perform(put(endpoint + "?createKey=true").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String retry = mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(first, retry);
        String changed = mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("synthetic", "different"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertNotEquals(first, changed);
        String other = mvc.perform(put(endpoint + "?createKey=true").with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertNotEquals(first, other);
        org.junit.jupiter.api.Assertions.assertFalse(first.contains("synthetic"));
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isBadRequest());
        jdbc.update("DELETE FROM account_commitment_keys WHERE owner_id = ?", alice);
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        String replacement = mvc.perform(put(endpoint + "?createKey=true").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertNotEquals(first, replacement);
    }

    @Test
    void durableAccountOperationsRaceCancellationAndRejectLateWrites() throws Exception {
        for (String action : new String[] {"ACCOUNT_CREATE", "ACCOUNT_EDIT", "ACCOUNT_DELETE", "ACCOUNT_BALANCE"}) {
            UUID account = UUID.randomUUID(), operation = UUID.randomUUID();
            if (!"ACCOUNT_CREATE".equals(action)) jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT')", account, alice, account.toString());
            AccountOperationService.Input input = switch (action) {
                case "ACCOUNT_CREATE" -> new AccountOperationService.Input(action, null, null, null, operation.toString(), "ACCOUNT", null, null);
                case "ACCOUNT_EDIT" -> new AccountOperationService.Input(action, account, 0L, null, operation.toString(), "WALLET", null, null);
                case "ACCOUNT_DELETE" -> new AccountOperationService.Input(action, account, 0L, 0L, null, null, null, null);
                default -> new AccountOperationService.Input(action, account, 0L, null, null, null, -123L, java.time.LocalDate.of(2026, 1, 1));
            };
            var start = new java.util.concurrent.CountDownLatch(1);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var write = pool.submit(() -> { start.await(); try { accountOperationService.apply(operation, input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                var cancel = pool.submit(() -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                start.countDown(); boolean applied = write.get(), canceled = cancel.get();
                org.junit.jupiter.api.Assertions.assertNotEquals(applied, canceled);
                org.junit.jupiter.api.Assertions.assertEquals(applied ? "APPLIED" : "CANCELED", jdbc.queryForObject("SELECT status FROM ledger_operations WHERE owner_id = ? AND id = ?", String.class, alice, operation));
                if (canceled) org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> accountOperationService.apply(operation, input, () -> alice));
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void accountReceiptFailureRollsBackCreationAndDeletion() {
        UUID account = UUID.randomUUID(), operation = UUID.randomUUID();
        String fn = "synthetic_fail_" + UUID.randomUUID().toString().replace("-", ""), trigger = "synthetic_trigger_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE FUNCTION " + fn + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.id = '" + operation + "'::uuid THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON ledger_operations FOR EACH ROW EXECUTE FUNCTION " + fn + "()");
        try {
            var create = new AccountOperationService.Input("ACCOUNT_CREATE", null, null, null, "synthetic", "ACCOUNT", null, null);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> accountOperationService.apply(operation, create, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_accounts WHERE owner_id = ?", Long.class, alice));
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
            var delete = new AccountOperationService.Input("ACCOUNT_DELETE", account, 0L, 0L, null, null, null, null);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> accountOperationService.apply(operation, delete, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_accounts WHERE owner_id = ?", Long.class, alice));
            var balance = new AccountOperationService.Input("ACCOUNT_BALANCE", account, 0L, null, null, null, 0L, java.time.LocalDate.of(2026, 1, 1));
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> accountOperationService.apply(operation, balance, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT balance_revision FROM manual_accounts WHERE owner_id = ? AND id = ?", Long.class, alice, account));
        } finally { jdbc.execute("DROP TRIGGER " + trigger + " ON ledger_operations"); jdbc.execute("DROP FUNCTION " + fn + "()"); }
    }

    @Test
    void accountDeletionRacesAssignmentAndBalanceWithoutLosingData() throws Exception {
        for (boolean assignment : new boolean[] {true, false}) {
            UUID account = UUID.randomUUID(), transaction = UUID.randomUUID();
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT')", account, alice, account.toString());
            jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2026-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
            var delete = new AccountOperationService.Input("ACCOUNT_DELETE", account, 0L, 0L, null, null, null, null);
            var balance = new AccountOperationService.Input("ACCOUNT_BALANCE", account, 0L, null, null, null, 0L, java.time.LocalDate.of(2026, 1, 1));
            var start = new java.util.concurrent.CountDownLatch(1);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var remove = pool.submit(() -> { start.await(); try { accountOperationService.apply(UUID.randomUUID(), delete, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                var update = pool.submit(() -> { start.await(); try { if (assignment) accounts.assign(transaction, new AccountController.Assignment(account, 0L), () -> alice); else accountOperationService.apply(UUID.randomUUID(), balance, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                start.countDown(); org.junit.jupiter.api.Assertions.assertNotEquals(remove.get(), update.get());
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void transferPairsCompeteForSharedMemberAndCancelIsDurable() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        UUID aa = UUID.randomUUID(), ab = UUID.randomUUID(), ac = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'a', 'ACCOUNT'), (?, ?, 'b', 'ACCOUNT'), (?, ?, 'c', 'ACCOUNT')", aa, alice, ab, alice, ac, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES (?, ?, '2026-01-01', 'a', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-01', 'b', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-01', 'c', 123, 'OWN_TRANSFER', ?)", a, alice, aa, b, alice, ab, c, alice, ac);
        var one = new TransferService.Input("TRANSFER_LINK", a, 0L, b, 0L, null);
        var two = new TransferService.Input("TRANSFER_LINK", b, 0L, c, 0L, null);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var left = pool.submit(() -> { start.await(); try { transferService.apply(UUID.randomUUID(), one, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            var right = pool.submit(() -> { start.await(); try { transferService.apply(UUID.randomUUID(), two, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            start.countDown(); org.junit.jupiter.api.Assertions.assertNotEquals(left.get(), right.get());
            org.junit.jupiter.api.Assertions.assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM transfer_members WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
            var reversed = new TransferService.Input("TRANSFER_LINK", b, 0L, a, 0L, null);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> transferService.apply(UUID.randomUUID(), reversed, () -> alice));
            UUID canceled = UUID.randomUUID(); ledgerOperations.cancel(canceled, () -> alice);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> transferService.apply(canceled, one, () -> alice));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void transferPaginationExposesOldCandidatesAndOldLinks() throws Exception {
        UUID account = UUID.randomUUID(), otherAccount = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT'), (?, ?, 'synthetic other', 'ACCOUNT')", account, alice, otherAccount, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) SELECT md5('transfer-pagination-' || i)::uuid, ?, '2026-01-01', 'synthetic', 123, 'OWN_TRANSFER', CASE WHEN i % 2 = 0 THEN ?::uuid ELSE ?::uuid END FROM generate_series(1, 603) i", alice, account, otherAccount);
        jdbc.update("INSERT INTO transfer_links (owner_id, id, first_id, second_id) SELECT ?, md5('transfer-link-' || i)::uuid, md5('transfer-pagination-' || (i * 2))::uuid, md5('transfer-pagination-' || (i * 2 + 1))::uuid FROM generate_series(1, 201) i", alice);
        jdbc.update("INSERT INTO transfer_members (owner_id, link_id, transaction_id) SELECT owner_id, id, first_id FROM transfer_links WHERE owner_id = ? UNION ALL SELECT owner_id, id, second_id FROM transfer_links WHERE owner_id = ?", alice, alice);
        mvc.perform(get("/api/transfers").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.moreCandidates").value(true)).andExpect(jsonPath("$.moreLinks").value(true)).andExpect(jsonPath("$.candidates.length()").value(200)).andExpect(jsonPath("$.links.length()").value(200));
        mvc.perform(get("/api/transfers?candidateOffset=200&linkOffset=200").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.moreCandidates").value(false)).andExpect(jsonPath("$.moreLinks").value(false)).andExpect(jsonPath("$.candidates.length()").value(1)).andExpect(jsonPath("$.links.length()").value(1));
        mvc.perform(get("/api/transfers?candidateOffset=-1").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/transfers").with(user(bob))).andExpect(status().isOk()).andExpect(jsonPath("$.links.length()").value(0));
    }

    @Test
    void transferLinkSerializesAgainstDeletionEditingAndAccountChange() throws Exception {
        for (String change : new String[] {"DELETE", "EDIT", "ACCOUNT"}) {
            UUID a = UUID.randomUUID(), b = UUID.randomUUID(), aa = UUID.randomUUID(), ab = UUID.randomUUID();
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT'), (?, ?, ?, 'ACCOUNT')", aa, alice, aa.toString(), ab, alice, ab.toString());
            jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES (?, ?, '2026-01-01', 'synthetic a', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-01', 'synthetic b', 123, 'OWN_TRANSFER', ?)", a, alice, aa, b, alice, ab);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            var start = new java.util.concurrent.CountDownLatch(1);
            try {
                var link = pool.submit(() -> { start.await(); try { transferService.apply(UUID.randomUUID(), new TransferService.Input("TRANSFER_LINK", a, 0L, b, 0L, null), () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                var update = pool.submit(() -> { start.await(); try {
                    switch (change) {
                        case "DELETE" -> ledger.delete(a, alice);
                        case "EDIT" -> ledger.update(a, alice, 0, java.time.LocalDate.of(2026, 1, 1), "changed", 124, Transaction.Kind.OWN_TRANSFER);
                        default -> accounts.assign(a, new AccountController.Assignment(null, 0L), () -> alice);
                    }
                    return true;
                } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                start.countDown(); org.junit.jupiter.api.Assertions.assertNotEquals(link.get(), update.get());
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void cancellationAndTransferWritesHaveOneDurableWinner() throws Exception {
        for (boolean unlink : new boolean[] {false, true}) {
            UUID a = UUID.randomUUID(), b = UUID.randomUUID(), aa = UUID.randomUUID(), ab = UUID.randomUUID(), initial = UUID.randomUUID(), op = UUID.randomUUID();
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT'), (?, ?, ?, 'ACCOUNT')", aa, alice, aa.toString(), ab, alice, ab.toString());
            jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES (?, ?, '2026-01-01', 'synthetic a', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-01', 'synthetic b', 123, 'OWN_TRANSFER', ?)", a, alice, aa, b, alice, ab);
            var link = new TransferService.Input("TRANSFER_LINK", a, 0L, b, 0L, null);
            if (unlink) transferService.apply(initial, link, () -> alice);
            var input = unlink ? new TransferService.Input("TRANSFER_UNLINK", null, null, null, null, initial) : link;
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            var start = new java.util.concurrent.CountDownLatch(1);
            try {
                var write = pool.submit(() -> { start.await(); try { transferService.apply(op, input, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                var cancel = pool.submit(() -> { start.await(); try { ledgerOperations.cancel(op, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
                start.countDown(); boolean applied = write.get(), canceled = cancel.get();
                org.junit.jupiter.api.Assertions.assertNotEquals(applied, canceled);
                org.junit.jupiter.api.Assertions.assertEquals(applied ? "APPLIED" : "CANCELED", jdbc.queryForObject("SELECT status FROM ledger_operations WHERE owner_id = ? AND id = ?", String.class, alice, op));
                if (canceled) org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> transferService.apply(op, input, () -> alice));
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void transferReceiptFailureRollsBackBothLinkTables() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), aa = UUID.randomUUID(), ab = UUID.randomUUID(), op = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'a', 'ACCOUNT'), (?, ?, 'b', 'ACCOUNT')", aa, alice, ab, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES (?, ?, '2026-01-01', 'a', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-01', 'b', 123, 'OWN_TRANSFER', ?)", a, alice, aa, b, alice, ab);
        String fn = "synthetic_fail_" + UUID.randomUUID().toString().replace("-", ""), trigger = "synthetic_trigger_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE FUNCTION " + fn + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.id = '" + op + "'::uuid THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON ledger_operations FOR EACH ROW EXECUTE FUNCTION " + fn + "()");
        try {
            var input = new TransferService.Input("TRANSFER_LINK", a, 0L, b, 0L, null);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> transferService.apply(op, input, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM transfer_links WHERE owner_id = ?", Long.class, alice));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM transfer_members WHERE owner_id = ?", Long.class, alice));
            UUID linkId = UUID.randomUUID(); transferService.apply(linkId, input, () -> alice);
            var unlink = new TransferService.Input("TRANSFER_UNLINK", null, null, null, null, linkId);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> transferService.apply(op, unlink, () -> alice));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM transfer_links WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
            org.junit.jupiter.api.Assertions.assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM transfer_members WHERE owner_id = ? AND unlinked_at IS NULL", Long.class, alice));
        } finally { jdbc.execute("DROP TRIGGER " + trigger + " ON ledger_operations"); jdbc.execute("DROP FUNCTION " + fn + "()"); }
    }

    @Test
    void explicitTransferLinkProtectsBothMembersAndCanBeUndone() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), accountA = UUID.randomUUID(), accountB = UUID.randomUUID(), link = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic a', 'ACCOUNT'), (?, ?, 'synthetic b', 'ACCOUNT')", accountA, alice, accountB, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES (?, ?, '2026-01-01', 'synthetic a', 123, 'OWN_TRANSFER', ?), (?, ?, '2026-01-02', 'synthetic b', 123, 'OWN_TRANSFER', ?)", a, alice, accountA, b, alice, accountB);
        String body = "{\"action\":\"TRANSFER_LINK\",\"firstId\":\"" + a + "\",\"firstRevision\":0,\"secondId\":\"" + b + "\",\"secondRevision\":0}";
        String endpoint = "/api/ledger-operations/" + link + "/transfer";
        mvc.perform(put(endpoint).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(endpoint).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"firstRevision\":0", "\"firstRevision\":0.5"))).andExpect(status().isBadRequest());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"firstRevision\":0", "\"firstRevision\":0,\"firstRevision\":1"))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE manual_transactions SET account_id = ? WHERE owner_id = ? AND id = ?", accountA, alice, b);
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        jdbc.update("UPDATE manual_transactions SET account_id = ?, amount_minor = 124 WHERE owner_id = ? AND id = ?", accountB, alice, b);
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        jdbc.update("UPDATE manual_transactions SET amount_minor = 123 WHERE owner_id = ? AND id = ?", alice, b);
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"firstRevision\":0", "\"firstRevision\":1"))).andExpect(status().isConflict());
        mvc.perform(get("/api/transfers").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.links[0].id").value(link.toString()));
        mvc.perform(delete("/api/transactions/" + a).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/transaction/" + b).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":null,\"revision\":0}")).andExpect(status().isConflict());
        UUID undo = UUID.randomUUID();
        String unlink = "{\"action\":\"TRANSFER_UNLINK\",\"linkId\":\"" + link + "\"}";
        mvc.perform(put("/api/ledger-operations/" + undo + "/transfer").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unlink)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + undo + "/transfer").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unlink)).andExpect(status().isNoContent());
        UUID newLink = UUID.randomUUID();
        String reversed = "{\"action\":\"TRANSFER_LINK\",\"firstId\":\"" + b + "\",\"firstRevision\":0,\"secondId\":\"" + a + "\",\"secondRevision\":0}";
        mvc.perform(put("/api/ledger-operations/" + newLink + "/transfer").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(reversed)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/transfer").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unlink)).andExpect(status().isConflict());
        mvc.perform(delete("/api/transactions/" + a).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/transfer").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"TRANSFER_UNLINK\",\"linkId\":\"" + newLink + "\"}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/transactions/" + a).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(4L, jdbc.queryForObject("SELECT count(*) FROM transfer_members WHERE owner_id = ? AND unlinked_at IS NOT NULL", Long.class, alice));
    }

    @Test
    void civilDateCreateKeepsTheOriginalDayOnReplay() {
        UUID operation = UUID.randomUUID();
        LocalDate day = LocalDate.of(1582, 10, 10);
        var input = new LedgerController.NewEntry(day, "Synthetic", 123L, Transaction.Kind.EXPENSE);
        UUID id = ledgerController.create(input, operation, () -> alice).getBody().id();
        assertEquals(id, ledgerController.create(input, operation, () -> alice).getBody().id());
        assertEquals(true, jdbc.queryForObject("SELECT occurred_on = DATE '1582-10-10' AND original_occurred_on = occurred_on "
                + "FROM manual_transactions WHERE owner_id = ? AND request_id = ?", Boolean.class, alice, operation));
        var result = ledgerController.month("1582-10", () -> alice);
        assertEquals(1, result.transactions().size());
        assertEquals(day, result.transactions().getFirst().date());
        assertEquals(123L, result.expensesMinor());
    }

    @Test
    void civilDateEditMatchesTheReceiptWithoutChangingTheOriginal() {
        UUID id = UUID.randomUUID(), edit = UUID.randomUUID();
        ledger.insert(id, UUID.randomUUID(), alice, LocalDate.of(1582, 10, 4), "Synthetic", 100, Transaction.Kind.EXPENSE);
        LocalDate changed = LocalDate.of(1582, 10, 12);
        var input = new LedgerOperationController.Input("EDIT", id, 0L, changed, "Another", 105L, Transaction.Kind.EXPENSE);
        ledgerOperations.apply(edit, input, () -> alice);
        ledgerOperations.apply(edit, input, () -> alice);
        assertEquals(true, jdbc.queryForObject("SELECT t.occurred_on = DATE '1582-10-12' AND t.revision = 1 "
                + "AND t.original_occurred_on = DATE '1582-10-04' AND o.status = 'APPLIED' "
                + "AND t.occurred_on = (o.payload->>'date')::date FROM manual_transactions t "
                + "JOIN ledger_operations o ON o.owner_id = t.owner_id AND o.transaction_id = t.id "
                + "WHERE t.owner_id = ? AND o.id = ?", Boolean.class, alice, edit));
        assertEquals(changed, ledgerController.month("1582-10", () -> alice).transactions().getFirst().date());
    }

    @Test
    void civilDateCsvAcceptsReimportAndRejectsAOneDayConflictAtomically() throws Exception {
        String header = "id,date,description,amount_minor,kind\n";
        String row = "one,1582-10-10,Synthetic,123,EXPENSE\n";
        String preview = "/api/manual-csv/preview";
        mvc.perform(post(preview).with(user(alice)).with(csrf()).contentType("text/csv").content(header + row))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("NEW"));
        for (int i = 0; i < 2; i++) {
            mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                    .contentType("text/csv").content(header + row)).andExpect(status().isNoContent());
            mvc.perform(post(preview).with(user(alice)).with(csrf()).contentType("text/csv").content(header + row))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("REPEATED"));
        }
        String batch = header + "two,1582-10-02,Synthetic,123,EXPENSE\n" + row.replace("10-10", "10-11");
        mvc.perform(post(preview).with(user(alice)).with(csrf()).contentType("text/csv").content(batch))
                .andExpect(status().isOk()).andExpect(jsonPath("$[1].state").value("CONFLICT"));
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(batch)).andExpect(status().isConflict());
        assertEquals(true, jdbc.queryForObject("SELECT occurred_on = DATE '1582-10-10' AND original_occurred_on = occurred_on "
                + "FROM manual_transactions WHERE owner_id = ?", Boolean.class, alice));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Integer.class, alice));
    }

    @Test
    void civilDateRefundAcceptsThePurchaseDayAndRejectsItsEve() {
        UUID purchase = UUID.randomUUID(), refund = UUID.randomUUID();
        LocalDate day = LocalDate.of(1582, 10, 9);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) "
                + "VALUES (?, ?, DATE '1582-10-09', 'Synthetic', 150, 'CARD_PURCHASE')", purchase, alice);
        var early = new RefundService.Input("REFUND_CREATE", purchase, 0L, day.minusDays(1), 70L, null);
        var error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> refundService.apply(UUID.randomUUID(), early, () -> alice));
        assertEquals(409, error.getStatusCode().value());
        var input = new RefundService.Input("REFUND_CREATE", purchase, 0L, day, 70L, null);
        refundService.apply(refund, input, () -> alice);
        refundService.apply(refund, input, () -> alice);
        assertEquals(day.toString(), refundService.candidates(alice, 0).candidates().getFirst().date());
        assertEquals(true, jdbc.queryForObject("SELECT occurred_on = DATE '1582-10-09' AND original_date = occurred_on "
                + "FROM manual_refunds WHERE owner_id = ?", Boolean.class, alice));
        var summary = ledgerController.month("1582-10", () -> alice);
        assertEquals(day, summary.refunds().getFirst().date());
        assertEquals(day, summary.refunds().getFirst().originalDate());
        assertEquals(80L, summary.expensesMinor());
    }

    @Test
    void civilDateTransferCandidatesAndLinkedDatesMatchTheEntries() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), from = UUID.randomUUID(), to = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES "
                + "(?, ?, 'Synthetic A', 'ACCOUNT'), (?, ?, 'Synthetic B', 'ACCOUNT')", from, alice, to, alice);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) "
                + "VALUES (?, ?, DATE '1582-10-06', 'Synthetic A', 123, 'OWN_TRANSFER', ?), "
                + "(?, ?, DATE '1582-10-07', 'Synthetic B', 123, 'OWN_TRANSFER', ?)", a, alice, from, b, alice, to);
        var candidates = transferService.list(alice, 0, 0).candidates();
        assertEquals("1582-10-07", candidates.getFirst().date());
        assertEquals("1582-10-06", candidates.getLast().date());
        var pair = new TransferService.Input("TRANSFER_LINK", a, 0L, b, 0L, null);
        transferService.apply(UUID.randomUUID(), pair, () -> alice);
        var link = transferService.list(alice, 0, 0).links().getFirst();
        assertEquals("1582-10-06", link.firstDate());
        assertEquals("1582-10-07", link.secondDate());
    }

    @Test
    void civilDateSkippedInAPacificTimeZoneStillBelongsToDecember() {
        // Also run this case in a fork with -Duser.timezone=Pacific/Kiritimati, which skipped 1994-12-31.
        LocalDate day = LocalDate.of(1994, 12, 31);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, day, "Synthetic", 99, Transaction.Kind.EXPENSE);
        assertEquals(true, jdbc.queryForObject("SELECT occurred_on = DATE '1994-12-31' FROM manual_transactions "
                + "WHERE owner_id = ?", Boolean.class, alice));
        var period = java.time.YearMonth.from(day);
        var months = evolutionService.report(alice, period, period.plusMonths(1)).months();
        assertEquals("99", months.getFirst().expensesMinor());
        assertEquals(false, months.getLast().hasRecords());
    }

    @Test
    void concurrentCsvBatchesDeduplicateByOwnerAndStableRowId() throws Exception {
        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\nsame,2026-01-01,Synthetic,123,EXPENSE");
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { start.await(); manualCsvService.apply(alice, UUID.randomUUID(), "digest-a", rows); return null; });
            var second = pool.submit(() -> { start.await(); manualCsvService.apply(alice, UUID.randomUUID(), "digest-b", rows); return null; });
            start.countDown(); first.get(); second.get();
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void cancellationAndCsvImportHaveOneDurableWinner() throws Exception {
        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\nsame,2026-01-01,Synthetic,123,EXPENSE");
        UUID id = UUID.randomUUID();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var apply = pool.submit(() -> { start.await(); try { manualCsvService.apply(alice, id, "digest", rows); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            var cancel = pool.submit(() -> { start.await(); try { ledgerOperations.cancel(id, () -> alice); return true; } catch (org.springframework.web.server.ResponseStatusException conflict) { return false; } });
            start.countDown(); boolean applied = apply.get(), canceled = cancel.get();
            org.junit.jupiter.api.Assertions.assertNotEquals(applied, canceled);
            org.junit.jupiter.api.Assertions.assertEquals(applied ? "APPLIED" : "CANCELED", jdbc.queryForObject("SELECT status FROM ledger_operations WHERE owner_id = ? AND id = ?", String.class, alice, id));
            org.junit.jupiter.api.Assertions.assertEquals(applied ? 1L : 0L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
            if (canceled) org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> manualCsvService.apply(alice, id, "digest", rows));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void csvPossibleDuplicatesAreAdvisoryOwnerScopedAndUseCurrentActiveValues() throws Exception {
        var date = LocalDate.of(2026, 1, 15);
        UUID manual = ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, date, "Synthetic manual", 101, Transaction.Kind.EXPENSE);
        UUID deleted = ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, date, "Synthetic deleted", 102, Transaction.Kind.EXPENSE);
        ledger.delete(deleted, alice);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), bob, date, "Synthetic other owner", 103, Transaction.Kind.EXPENSE);
        String header = "id,date,description,amount_minor,kind\n";
        var imported = ManualCsv.parse(header + "old,2026-01-15,Synthetic imported,104,EXPENSE");
        manualCsvService.apply(alice, UUID.randomUUID(), "old-digest", imported);
        String csv = header + String.join("\n",
                "a,2026-01-15,Other description,101,EXPENSE",
                "b,2026-01-15,Synthetic,102,EXPENSE",
                "c,2026-01-15,Synthetic,103,EXPENSE",
                "d,2026-01-15,Synthetic,104,EXPENSE",
                "e,2026-01-16,Synthetic,101,EXPENSE",
                "f,2026-01-15,Synthetic,101,INCOME",
                "g,2026-01-15,Synthetic first,105,CARD_PURCHASE",
                "h,2026-01-15,Synthetic second,105,CARD_PURCHASE",
                "old,2026-01-15,Synthetic imported,104,EXPENSE");
        var rows = ManualCsv.parse(csv);
        var preview = manualCsvService.preview(alice, rows);
        assertEquals(java.util.List.of(true, false, false, true, false, false, true, true, false),
                preview.stream().map(ManualCsvService.Preview::possibleDuplicate).toList());
        assertEquals("REPEATED", preview.getLast().state());
        assertEquals(false, manualCsvService.preview(bob, rows).getFirst().possibleDuplicate());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv")
                .content(header + "a,2026-01-15,Other description,101,EXPENSE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].possibleDuplicate").value(true))
                .andExpect(jsonPath("$[0].description").value("Other description"))
                .andExpect(jsonPath("$[0]", org.hamcrest.Matchers.aMapWithSize(7)));
        org.junit.jupiter.api.Assertions.assertTrue(ledger.update(manual, alice, 0, date, "Edited synthetic", 106, Transaction.Kind.EXPENSE));
        assertEquals(false, manualCsvService.preview(alice, rows).getFirst().possibleDuplicate());
        manualCsvService.apply(alice, UUID.randomUUID(), "new-digest", rows);
        assertEquals(9L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        var repeated = manualCsvService.preview(alice, rows);
        assertEquals(true, repeated.stream().allMatch(row -> "REPEATED".equals(row.state()) && !row.possibleDuplicate()));
    }

    @Test
    void csvPreviewUsesOneStatementAtTheLimitAndPreservesMixedRows() throws Exception {
        String header = "id,date,description,amount_minor,kind\n";
        var day = LocalDate.of(2026, 1, 15);
        manualCsvService.apply(alice, UUID.randomUUID(), "original-digest", ManualCsv.parse(header + String.join("\n",
                "repeated,2026-01-15,Original repeated,101,EXPENSE",
                "changed,2026-01-15,Original conflict,102,EXPENSE",
                "deleted,2026-01-15,Original deleted,103,EXPENSE")));
        manualCsvService.apply(bob, UUID.randomUUID(), "other-digest", ManualCsv.parse(header +
                "other,2026-01-15,Other owner,104,EXPENSE"));
        UUID repeatedId = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = 'repeated'", UUID.class, alice);
        UUID changedId = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = 'changed'", UUID.class, alice);
        UUID deletedId = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = 'deleted'", UUID.class, alice);
        assertEquals(true, ledger.update(repeatedId, alice, 0, day, "Edited repeated", 201, Transaction.Kind.EXPENSE));
        assertEquals(true, ledger.update(changedId, alice, 0, day, "Edited conflict", 202, Transaction.Kind.EXPENSE));
        assertEquals(true, ledger.delete(deletedId, alice));

        StringBuilder csv = new StringBuilder(header).append(String.join("\n",
                "new-repeated,2026-01-15,New same original,101,EXPENSE",
                "repeated,2026-01-15,Original repeated,101,EXPENSE",
                "changed,2026-01-15,Changed description,102,EXPENSE",
                "new-conflict,2026-01-15,New same conflict,102,EXPENSE",
                "deleted,2026-01-15,Original deleted,103,EXPENSE",
                "new-deleted,2026-01-15,New same deleted,103,EXPENSE",
                "other,2026-01-15,Other owner,104,EXPENSE",
                "z-first,2026-01-15,First duplicate,105,CARD_PURCHASE",
                "a-second,2026-01-15,Second duplicate,105,CARD_PURCHASE",
                "current,2026-01-15,New current amount,201,EXPENSE"));
        for (int i = 10; i < 200; i++) {
            csv.append("\nrow-").append(i).append(",2026-01-15,Item O'Brien,").append(1000 + i).append(",EXPENSE");
        }
        var rows = ManualCsv.parse(csv.toString());
        assertEquals(200, rows.size());
        var expected = new java.util.ArrayList<ManualCsvService.Preview>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            String state = i == 1 ? "REPEATED" : i == 2 || i == 4 ? "CONFLICT" : "NEW";
            expected.add(new ManualCsvService.Preview(row.id(), row.date().toString(), row.description(),
                    row.amountMinor(), row.kind().name(), state, i >= 7 && i <= 9, null, i == 1 ? Boolean.FALSE : null));
        }
        assertEquals(expected, manualCsvService.preview(alice, rows));

        // Count JDBC statements in the isolated connection rather than relying on SQL text or a timing threshold.
        var statements = new java.util.concurrent.atomic.AtomicInteger();
        try (var database = jdbc.getDataSource().getConnection()) {
            var service = new ManualCsvService(countingJdbc(database, statements), ledger);
            assertEquals(java.util.List.of(), service.preview(alice, java.util.List.of()));
            assertEquals(0, statements.get());
            assertEquals(expected, service.preview(alice, rows));
            assertEquals(1, statements.get());
        }
    }

    @Test
    void pocketPreviewRequiresAnUpdatedPanelEvenForAnIdenticalCopy() throws Exception {
        String prefix = "id,date,description,amount_minor,kind\n";
        String row = "pocket_" + UUID.randomUUID() + ",2026-01-15,Synthetic,123,EXPENSE";
        String other = "pocket_label,2026-01-16,Another,456,INCOME";
        manualCsvService.apply(alice, UUID.randomUUID(), "initial", ManualCsv.parse(prefix + row));
        String path = "/api/manual-csv/preview";
        String mixed = prefix + other + "\n" + row;
        // A tab from the previous release removes any REPEATED row without checking its current values.
        mvc.perform(post(path).with(user(alice)).with(csrf()).contentType("text/csv").content(mixed))
                .andExpect(status().isConflict());
        mvc.perform(post(path).with(user(alice)).with(csrf()).header("X-Clara-Pocket", "2")
                .contentType("text/csv").content(prefix + row)).andExpect(status().isConflict());
        mvc.perform(post(path).with(user(alice)).with(csrf()).contentType("text/csv").content(prefix + other))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("NEW"));
        mvc.perform(post(path).with(user(alice)).with(csrf()).header("X-Clara-Pocket", "3")
                .contentType("text/csv").content(mixed)).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].state").value("REPEATED")).andExpect(jsonPath("$[1].matchesCurrent").value(true));
        UUID id = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ?", UUID.class, alice);
        assertEquals(true, ledger.update(id, alice, 0, java.time.LocalDate.of(2026, 1, 15), "Edited", 123, Transaction.Kind.EXPENSE));
        mvc.perform(post(path).with(user(alice)).with(csrf()).contentType("text/csv").content(prefix + row))
                .andExpect(status().isConflict());
        mvc.perform(post(path).with(user(alice)).with(csrf()).header("X-Clara-Pocket", "3")
                .contentType("text/csv").content(prefix + row)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("REPEATED")).andExpect(jsonPath("$[0].matchesCurrent").value(false));
    }

    @Test
    void csvReimportPreservesEditsAndComparesEachCurrentPocketField() {
        String key = "pocket_" + UUID.randomUUID();
        String prefix = "id,date,description,amount_minor,kind\n" + key + ",";
        var rows = ManualCsv.parse(prefix + "2026-01-15,Synthetic,123,EXPENSE");
        manualCsvService.apply(alice, UUID.randomUUID(), "initial", rows);
        UUID id = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = ?",
                UUID.class, alice, key);
        long revision = 0;
        for (String edit : List.of("2026-01-16,Synthetic,123,EXPENSE", "2026-01-15,Edited,123,EXPENSE",
                "2026-01-15,Synthetic,124,EXPENSE", "2026-01-15,Synthetic,123,INCOME")) {
            var current = ManualCsv.parse(prefix + edit).getFirst();
            assertEquals(true, ledger.update(id, alice, revision++, current.date(), current.description(),
                    current.amountMinor(), current.kind()));
            manualCsvService.apply(alice, UUID.randomUUID(), "retry", rows);
            var preview = manualCsvService.preview(alice, rows).getFirst();
            assertEquals("REPEATED", preview.state());
            assertEquals(Boolean.FALSE, preview.matchesCurrent());
            assertEquals("Synthetic", preview.description());
            assertEquals(123, preview.amountMinor());
        }
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
        var original = rows.getFirst();
        assertEquals(true, ledger.update(id, alice, revision, original.date(), original.description(),
                original.amountMinor(), original.kind()));
        assertEquals(Boolean.TRUE, manualCsvService.preview(alice, rows).getFirst().matchesCurrent());
    }

    @Test
    void csvBatchIsAtomicIdempotentOwnerScopedAndCancelable() throws Exception {
        String csv = "id,date,description,amount_minor,kind\na,2026-01-01,Synthetic,123,EXPENSE\nb,2026-01-02,Synthetic,123,EXPENSE\n";
        UUID op = UUID.randomUUID();
        String endpoint = "/api/manual-csv/" + op;
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(csv)).andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("NEW"));
        mvc.perform(put(endpoint).with(user(alice)).contentType("text/csv").content(csv)).andExpect(status().isForbidden());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(csv)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(csv)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(csv.replace("123", "124"))).andExpect(status().isConflict());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(csv))
                .andExpect(jsonPath("$[0].state").value("REPEATED")).andExpect(jsonPath("$[0].matchesCurrent").value(true));
        mvc.perform(post("/api/manual-csv/preview").with(user(bob)).with(csrf()).contentType("text/csv").content(csv))
                .andExpect(jsonPath("$[0].state").value("NEW")).andExpect(jsonPath("$[0].matchesCurrent").doesNotHaveJsonPath());
        String conflicting = "id,date,description,amount_minor,kind\nc,2026-01-01,New,12,EXPENSE\na,2026-01-01,Changed,123,EXPENSE\n";
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType("text/csv").content(conflicting)).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        UUID edited = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = 'a'", UUID.class, alice);
        UUID removed = jdbc.queryForObject("SELECT transaction_id FROM manual_csv_rows WHERE owner_id = ? AND external_id = 'b'", UUID.class, alice);
        org.junit.jupiter.api.Assertions.assertTrue(ledger.update(edited, alice, 0, java.time.LocalDate.of(2026, 1, 1), "Edited", 456, Transaction.Kind.EXPENSE));
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(csv))
                .andExpect(jsonPath("$[0].state").value("REPEATED")).andExpect(jsonPath("$[0].matchesCurrent").value(false))
                .andExpect(jsonPath("$[0].description").value("Synthetic")).andExpect(jsonPath("$[0].amountMinor").value(123));
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(removed, alice));
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(csv))
                .andExpect(jsonPath("$[1].state").value("CONFLICT")).andExpect(jsonPath("$[1].matchesCurrent").doesNotHaveJsonPath());
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType("text/csv").content(csv)).andExpect(status().isConflict());
        UUID canceled = UUID.randomUUID();
        mvc.perform(put("/api/ledger-operations/" + canceled + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-csv/" + canceled).with(user(alice)).with(csrf()).contentType("text/csv").content(csv)).andExpect(status().isConflict());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(new byte[] {(byte) 0xff})).andExpect(status().isBadRequest());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(new byte[65537])).andExpect(status().isPayloadTooLarge());
    }

    @Test
    void csvAccountSelectionLinksOnlyNewRowsAndPreservesIdempotentReceipts() throws Exception {
        String header = "id,date,description,amount_minor,kind";
        UUID account = UUID.randomUUID(), another = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'Synthetic first', 'ACCOUNT'), " +
                "(?, ?, 'Synthetic second', 'WALLET')", account, alice, another, alice);
        String old = "old,2026-01-01,Synthetic original,123,EXPENSE";
        String added = "new,2026-01-02,Synthetic new,456,INCOME";
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(header + "\n" + old)).andExpect(status().isNoContent());
        String selected = header + ",account_id\n" + old + "," + account + "\n" + added + "," + account;
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(selected))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("REPEATED"))
                .andExpect(jsonPath("$[1].state").value("NEW"))
                .andExpect(jsonPath("$[0].accountId").value(account.toString()))
                .andExpect(jsonPath("$[1].accountId").value(account.toString()));
        UUID operation = UUID.randomUUID();
        String endpoint = "/api/manual-csv/" + operation;
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(selected)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(selected)).andExpect(status().isNoContent());
        assertEquals(null, importedAccount(alice, "old"));
        assertEquals(account, importedAccount(alice, "new"));
        assertEquals(0L, jdbc.queryForObject("SELECT t.revision FROM manual_csv_rows c JOIN manual_transactions t ON t.owner_id=c.owner_id AND t.id=c.transaction_id WHERE c.owner_id=? AND c.external_id='new'", Long.class, alice));

        String switched = selected.replace(account.toString(), another.toString());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(switched)).andExpect(status().isConflict());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(switched))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("REPEATED"))
                .andExpect(jsonPath("$[1].state").value("REPEATED")).andExpect(jsonPath("$[1].accountId").value(another.toString()));
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(switched)).andExpect(status().isNoContent());
        assertEquals(null, importedAccount(alice, "old"));
        assertEquals(account, importedAccount(alice, "new"));
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf())
                .contentType("text/csv").content(header + "\n" + added))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].accountId").doesNotExist())
                .andExpect(jsonPath("$[0].matchesCurrent").value(true))
                .andExpect(jsonPath("$[0]", org.hamcrest.Matchers.aMapWithSize(8)));
    }

    @Test
    void csvAccountSelectionHonorsAppliedReceiptAfterUnusedAccountIsDeleted() throws Exception {
        String header = "id,date,description,amount_minor,kind";
        String row = "existing,2026-01-01,Synthetic original,123,EXPENSE";
        UUID account = UUID.randomUUID();
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(header + "\n" + row)).andExpect(status().isNoContent());
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'Synthetic unused', 'ACCOUNT')", account, alice);
        String selected = header + ",account_id\n" + row + "," + account;
        String endpoint = "/api/manual-csv/" + UUID.randomUUID();
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(selected)).andExpect(status().isNoContent());
        assertEquals(null, importedAccount(alice, "existing"));
        assertEquals(1, jdbc.update("DELETE FROM manual_accounts WHERE owner_id = ? AND id = ?", alice, account));

        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(selected)).andExpect(status().isNoContent());
        mvc.perform(put(endpoint).with(user(alice)).with(csrf()).contentType("text/csv").content(selected + "\n")).andExpect(status().isConflict());
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf())
                .contentType("text/csv").content(selected)).andExpect(status().isNotFound());
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(selected)).andExpect(status().isNotFound());
        assertEquals(null, importedAccount(alice, "existing"));
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM ledger_operations WHERE owner_id = ?", Long.class, alice));
    }

    @Test
    void csvAccountSelectionRejectsForeignMissingAndDeletedAccountsEqually() throws Exception {
        UUID foreign = UUID.randomUUID(), missing = UUID.randomUUID(), removable = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'Synthetic private', 'ACCOUNT'), " +
                "(?, ?, 'Synthetic removable', 'ACCOUNT')", foreign, bob, removable, alice);
        String selected = "id,date,description,amount_minor,kind,account_id\na,2026-01-01,Synthetic,123,EXPENSE,";
        for (UUID account : java.util.List.of(foreign, missing)) {
            var preview = mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf())
                    .contentType("text/csv").content(selected + account)).andExpect(status().isNotFound()).andReturn();
            org.junit.jupiter.api.Assertions.assertFalse(preview.getResponse().getContentAsString().contains(account.toString()));
            var applied = mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                    .contentType("text/csv").content(selected + account)).andExpect(status().isNotFound()).andReturn();
            org.junit.jupiter.api.Assertions.assertFalse(applied.getResponse().getContentAsString().contains(account.toString()));
            org.junit.jupiter.api.Assertions.assertFalse(applied.getResponse().getContentAsString().contains(bob));
        }
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(selected + removable))
                .andExpect(status().isOk());
        jdbc.update("DELETE FROM manual_accounts WHERE owner_id = ? AND id = ?", alice, removable);
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(selected + removable)).andExpect(status().isNotFound());
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM ledger_operations WHERE owner_id = ?", Long.class, alice));
    }

    @Test
    void csvAccountSelectionRollsBackNewLinkedRowsWhenALaterRowConflicts() throws Exception {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'Synthetic selected', 'ACCOUNT')", account, alice);
        String header = "id,date,description,amount_minor,kind,account_id\n";
        String original = "existing,2026-01-01,Synthetic original,123,EXPENSE," + account;
        mvc.perform(put("/api/manual-csv/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType("text/csv").content(header + original)).andExpect(status().isNoContent());
        String conflict = header + "new,2026-01-01,Synthetic new,321,EXPENSE," + account + "\n"
                + original.replace("Synthetic original", "Changed description");
        mvc.perform(post("/api/manual-csv/preview").with(user(alice)).with(csrf()).contentType("text/csv").content(conflict))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("NEW")).andExpect(jsonPath("$[1].state").value("CONFLICT"))
                .andExpect(jsonPath("$[1].accountId").value(account.toString()));
        UUID failed = UUID.randomUUID();
        mvc.perform(put("/api/manual-csv/" + failed).with(user(alice)).with(csrf()).contentType("text/csv").content(conflict))
                .andExpect(status().isConflict());
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Long.class, alice));
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM ledger_operations WHERE owner_id = ? AND id = ?", Long.class, alice, failed));
        assertEquals(account, importedAccount(alice, "existing"));
    }

    private UUID importedAccount(String owner, String externalId) {
        return jdbc.queryForObject("SELECT t.account_id FROM manual_csv_rows c JOIN manual_transactions t ON t.owner_id = c.owner_id"
                + " AND t.id = c.transaction_id WHERE c.owner_id = ? AND c.external_id = ?", UUID.class, owner, externalId);
    }

    @Test
    void receiptFailureRollsBackAssignment() throws Exception {
        UUID transaction = UUID.randomUUID(), category = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        String functionName = "synthetic_fail_" + UUID.randomUUID().toString().replace("-", "");
        String triggerName = "synthetic_trigger_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE FUNCTION " + functionName + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.id = '" + operation + "'::uuid THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER " + triggerName + " BEFORE INSERT ON ledger_operations FOR EACH ROW EXECUTE FUNCTION " + functionName + "()");
        try {
            String body = "{\"action\":\"CATEGORY\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"value\":\"" + category + "\"}";
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> ledgerOperations.assign(operation, assignmentRequest(body), () -> alice));
            org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT category_id FROM manual_transactions WHERE owner_id = ? AND id = ?", UUID.class, alice, transaction));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE owner_id = ? AND id = ?", Long.class, alice, transaction));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM ledger_operations WHERE owner_id = ? AND id = ?", Long.class, alice, operation));
        } finally {
            jdbc.execute("DROP TRIGGER " + triggerName + " ON ledger_operations");
            jdbc.execute("DROP FUNCTION " + functionName + "()");
        }
    }

    @Test
    void assignmentBodyIsReadBeforeOpeningTransaction() throws Exception {
        UUID transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        byte[] body = ("{\"action\":\"CATEGORY\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"value\":null}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var duringRead = new java.util.concurrent.atomic.AtomicBoolean();
        var stream = new jakarta.servlet.ServletInputStream() {
            private final java.io.ByteArrayInputStream source = new java.io.ByteArrayInputStream(body);
            @Override public boolean isFinished() { return source.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(jakarta.servlet.ReadListener listener) { }
            @Override public int read() { if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) duringRead.set(true); return source.read(); }
        };
        var request = org.mockito.Mockito.mock(jakarta.servlet.http.HttpServletRequest.class);
        org.mockito.Mockito.when(request.getContentLengthLong()).thenReturn(-1L);
        org.mockito.Mockito.when(request.getInputStream()).thenReturn(stream);
        ledgerOperations.assign(UUID.randomUUID(), request, () -> alice);
        org.junit.jupiter.api.Assertions.assertFalse(duringRead.get(), "reading the request must not hold a transaction");
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE owner_id = ? AND id = ?", Long.class, alice, transaction));
    }

    @Test
    void durableAssignmentRejectsOversizedChunkedBodyBeforeParsing() {
        var request = new org.springframework.mock.web.MockHttpServletRequest() {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContentType("application/json"); request.setContent("x".repeat(4097).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ledgerOperations.assign(UUID.randomUUID(), request, () -> alice));
        org.junit.jupiter.api.Assertions.assertEquals(413, error.getStatusCode().value());
        var knownLength = assignmentRequest("x".repeat(4097));
        var knownError = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ledgerOperations.assign(UUID.randomUUID(), knownLength, () -> alice));
        org.junit.jupiter.api.Assertions.assertEquals(413, knownError.getStatusCode().value());
        var invalidUtf8 = new org.springframework.mock.web.MockHttpServletRequest(); invalidUtf8.setContentType("application/json"); invalidUtf8.setContent(new byte[] {(byte) 0xff});
        var utf8Error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ledgerOperations.assign(UUID.randomUUID(), invalidUtf8, () -> alice));
        org.junit.jupiter.api.Assertions.assertEquals(400, utf8Error.getStatusCode().value());
    }

    @Test
    void assignmentAndCancellationAreSerialized() throws Exception {
        UUID transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        var body = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("action", "CATEGORY").put("targetId", transaction.toString()).put("revision", 0).putNull("value");
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var assign = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.assign(operation, assignmentRequest(body.toString()), () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(assign.get(15, java.util.concurrent.TimeUnit.SECONDS), cancel.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void concurrentDurableCategoryAndAccountAssignmentsCannotOverwriteRevision() throws Exception {
        UUID transaction = UUID.randomUUID(), category = UUID.randomUUID(), account = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var one = pool.submit((java.util.concurrent.Callable<Integer>) () -> assignmentStatus("CATEGORY", transaction, category, start));
            var two = pool.submit((java.util.concurrent.Callable<Integer>) () -> assignmentStatus("ACCOUNT", transaction, account, start));
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id = ?", Long.class, transaction));
        } finally { pool.shutdownNow(); }
    }

    private int assignmentStatus(String action, UUID transaction, UUID value, java.util.concurrent.CountDownLatch start) throws Exception {
        start.await();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var body = mapper.createObjectNode().put("action", action).put("targetId", transaction.toString()).put("revision", 0).put("value", value.toString());
        try { ledgerOperations.assign(UUID.randomUUID(), assignmentRequest(body.toString()), () -> alice); return 204; }
        catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
    }

    private org.springframework.mock.web.MockHttpServletRequest assignmentRequest(String body) {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setContentType("application/json"); request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void canceledDurableAssignmentCannotApplyLate() throws Exception {
        UUID transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        String body = "{\"action\":\"ACCOUNT\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"value\":null}";
        mvc.perform(put("/api/ledger-operations/" + operation + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + operation + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id = ?", Long.class, transaction));
    }

    @Test
    void durableAssignmentsPreserveNullAndAreOwnerScoped() throws Exception {
        UUID transaction = UUID.randomUUID(), category = UUID.randomUUID(), account = UUID.randomUUID(), op1 = UUID.randomUUID(), op2 = UUID.randomUUID();
        UUID otherCategory = UUID.randomUUID(); jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic-other')", otherCategory, bob);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        String body = "{\"action\":\"CATEGORY\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"value\":\"" + category + "\"}";
        String url = "/api/ledger-operations/" + op1 + "/assignment";
        mvc.perform(put(url).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace(",\"value\":\"" + category + "\"", ""))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"revision\":0", "\"revision\":0.5"))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"revision\":0", "\"revision\":\"0\""))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"revision\":0", "\"revision\":0,\"extra\":true"))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"value\":\"" + category + "\"", "\"value\":null,\"value\":\"" + category + "\""))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"value\":\"" + category + "\"", "\"value\":\"" + category + "\",\"value\":null"))).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id = ?", Long.class, transaction));
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace(category.toString(), otherCategory.toString()))).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace(category.toString(), account.toString()))).andExpect(status().isConflict());
        String unlink = "{\"action\":\"CATEGORY\",\"targetId\":\"" + transaction + "\",\"revision\":1,\"value\":null}";
        mvc.perform(put("/api/ledger-operations/" + op2 + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unlink)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT category_id FROM manual_transactions WHERE id = ?", UUID.class, transaction));
        mvc.perform(get("/api/ledger-operations/" + op2).with(user(alice))).andExpect(jsonPath("$.action").value("CATEGORY"));
        String accountBody = "{\"action\":\"ACCOUNT\",\"targetId\":\"" + transaction + "\",\"revision\":2,\"value\":\"" + account + "\"}";
        UUID accountOp = UUID.randomUUID();
        mvc.perform(put("/api/ledger-operations/" + accountOp + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(accountBody)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + accountOp + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(accountBody)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(account, jdbc.queryForObject("SELECT account_id FROM manual_transactions WHERE id = ?", UUID.class, transaction));
        String unlinkAccount = "{\"action\":\"ACCOUNT\",\"targetId\":\"" + transaction + "\",\"revision\":3,\"value\":null}";
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unlinkAccount)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT account_id FROM manual_transactions WHERE id = ?", UUID.class, transaction));
        String missing = "{\"action\":\"ACCOUNT\",\"targetId\":\"" + transaction + "\",\"revision\":4,\"value\":\"" + UUID.randomUUID() + "\"}";
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/assignment").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(missing)).andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(4L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id = ?", Long.class, transaction));
    }

    @Test
    void editAndDeleteCannotWinAfterTheirOperationIsCanceled() throws Exception {
        for (String action : java.util.List.of("EDIT", "DELETE")) {
            UUID transaction = UUID.randomUUID(), operation = UUID.randomUUID();
            jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, alice);
            var payload = "EDIT".equals(action)
                    ? new LedgerOperationController.Input(action, transaction, 0L, java.time.LocalDate.of(2024, 1, 1), "changed", 200L, Transaction.Kind.EXPENSE)
                    : new LedgerOperationController.Input(action, transaction, 0L, null, null, null, null);
            var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var apply = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.apply(operation, payload, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
                var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
                start.countDown();
                org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(apply.get(15, java.util.concurrent.TimeUnit.SECONDS), cancel.get(15, java.util.concurrent.TimeUnit.SECONDS)));
                if ("CANCELED".equals(ledgerOperations.receipt(operation, () -> alice).status())) {
                    org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ledgerOperations.apply(operation, payload, () -> alice));
                    org.junit.jupiter.api.Assertions.assertEquals(100L, jdbc.queryForObject("SELECT amount_minor FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL", Long.class, alice, transaction));
                }
            } finally { pool.shutdownNow(); }
        }
    }

    @Test
    void creationAndCancellationAreSerializedByOwnerAndOperation() throws Exception {
        UUID operation = UUID.randomUUID(); var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var create = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerController.create(new LedgerController.NewEntry(java.time.LocalDate.of(2024, 1, 1), "synthetic", 100L, Transaction.Kind.EXPENSE), operation, () -> alice); return 201; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { ledgerOperations.cancel(operation, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            start.countDown();
            int created = create.get(15, java.util.concurrent.TimeUnit.SECONDS), canceled = cancel.get(15, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.jupiter.api.Assertions.assertTrue((created == 201 && canceled == 409) || (created == 409 && canceled == 204));
            org.junit.jupiter.api.Assertions.assertEquals(created == 201 ? 1L : 0L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND request_id = ?", Long.class, alice, operation));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void legacyCreationReceiptCannotBeCanceledOrDuplicated() throws Exception {
        UUID transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind, original_occurred_on, original_description, original_amount_minor, original_kind) VALUES (?, ?, ?, '2024-01-01', 'synthetic', 100, 'EXPENSE', '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction, operation, alice);
        mvc.perform(get("/api/ledger-operations/" + operation).with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPLIED"));
        mvc.perform(put("/api/ledger-operations/" + operation + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", operation).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2024-01-01\",\"description\":\"synthetic\",\"amountMinor\":100,\"kind\":\"EXPENSE\"}")).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(transaction.toString()));
    }

    @Test
    void durableDeleteChecksTheFullNumericRevisionAndReplaysOnlyTheSameReceipt() throws Exception {
        for (long revision : new long[]{128L, 4_294_967_424L}) {
            UUID target = UUID.randomUUID(), operation = UUID.randomUUID();
            ledger.insert(target, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 100,
                    Transaction.Kind.EXPENSE);
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.update(
                    "UPDATE manual_transactions SET revision = ? WHERE owner_id = ? AND id = ?", revision, alice, target));
            String url = "/api/ledger-operations/" + operation;
            String request = """
                    {"action":"DELETE","targetId":"%s","revision":%d}
                    """;
            String valid = request.formatted(target, revision);
            String stale = request.formatted(target, revision == 128L ? 127L : 128L);
            mvc.perform(put(url).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                    .andExpect(status().isNotFound());
            mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(stale))
                    .andExpect(status().isConflict());
            mvc.perform(get(url).with(user(alice))).andExpect(status().isNotFound());
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL AND revision = ?",
                    Integer.class, alice, target, revision));
            for (int attempt = 0; attempt < 2; attempt++) {
                mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                        .andExpect(status().isNoContent());
            }
            mvc.perform(get(url).with(user(alice))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("APPLIED")).andExpect(jsonPath("$.action").value("DELETE"))
                    .andExpect(jsonPath("$.transactionId").value(target.toString()));
            mvc.perform(get(url).with(user(bob))).andExpect(status().isNotFound());
            mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(stale))
                    .andExpect(status().isConflict());
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NOT NULL",
                    Integer.class, alice, target));
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM ledger_operations WHERE owner_id = ? AND transaction_id = ? AND action = 'DELETE'",
                    Integer.class, alice, target));
        }
    }

    @Test
    void refundCandidatesFilterBeforePagingAndKeepTheTwoHundredthItem() throws Exception {
        jdbc.update("""
                INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind)
                SELECT gen_random_uuid(), ?, DATE '2026-01-01' + i, 'Synthetic', 100, 'EXPENSE'
                FROM generate_series(0, 199) i
                """, alice);
        var excluded = UUID.randomUUID();
        var day = LocalDate.of(2026, 12, 1);
        jdbc.update("""
                INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, deleted_at)
                VALUES (?, ?, ?, 'Refunded', 100, 'EXPENSE', null),
                       (gen_random_uuid(), ?, ?, 'Deleted', 100, 'EXPENSE', now()),
                       (gen_random_uuid(), ?, ?, 'Income', 100, 'INCOME', null),
                       (gen_random_uuid(), ?, ?, 'Other', 100, 'EXPENSE', null)
                """, excluded, alice, day, alice, day, alice, day, bob, day);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", excluded, 0L, day, 100L, null), () -> alice);
        var page = refundService.candidates(alice, 0);
        assertEquals(200, page.candidates().size());
        assertEquals(false, page.more());
        assertEquals("2026-01-01", page.candidates().getLast().date());
        assertEquals(200, page.candidates().stream().map(RefundService.Candidate::id).distinct().count());
        assertEquals(1, refundService.candidates(bob, 0).candidates().size());

        UUID oldest = UUID.randomUUID();
        ledger.insert(oldest, UUID.randomUUID(), alice, LocalDate.of(2025, 12, 31), "Card", 100, Transaction.Kind.CARD_PURCHASE);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", oldest, 0L, day, 35L, null), () -> alice);
        UUID canceled = UUID.randomUUID();
        refundService.apply(canceled, new RefundService.Input("REFUND_CREATE", oldest, 0L, day, 65L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, canceled), () -> alice);
        var first = refundService.candidates(alice, 0);
        assertEquals(page.candidates(), first.candidates());
        assertEquals(true, first.more());
        var last = refundService.candidates(alice, 200);
        assertEquals(1, last.candidates().size());
        assertEquals(false, last.more());
        assertEquals(oldest, last.candidates().getFirst().id());
        assertEquals(35, last.candidates().getFirst().refundedMinor());
        assertEquals(List.of(), refundService.candidates(alice, 201).candidates());
        mvc.perform(get("/api/refunds/candidates?offset=-1").with(user(alice))).andExpect(status().isBadRequest());
    }

    @Test
    void refundCandidatesRejectADifferentLedgerContextWithoutReturningItsContents() throws Exception {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ledger.insert(first, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic-a", 10000,
                Transaction.Kind.EXPENSE);
        ledger.insert(second, UUID.randomUUID(), bob, java.time.LocalDate.of(2026, 12, 1), "synthetic-b", 20000,
                Transaction.Kind.CARD_PURCHASE);
        String context = ledgerContext(alice);
        String url = "/api/refunds/candidates?offset=0";
        mvc.perform(get(url).with(user(alice)).header("X-Ledger-Context", context))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidates.length()").value(1))
                .andExpect(jsonPath("$.candidates[0].id").value(first.toString()));
        mvc.perform(get(url).with(user(bob)).header("X-Ledger-Context", context))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.candidates").doesNotExist());
        mvc.perform(get(url).with(user(alice)).header("X-Ledger-Context", UUID.randomUUID()))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.candidates").doesNotExist());
        mvc.perform(get(url).with(user(bob))).andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates.length()").value(1))
                .andExpect(jsonPath("$.candidates[0].id").value(second.toString()));
    }

    private String ledgerContext(String owner) throws Exception {
        var response = mvc.perform(get("/api/ledger-operations/context").with(user(owner)))
                .andExpect(status().isOk()).andReturn().getResponse();
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getContentAsString())
                .get("ownerToken").asText();
    }

    @Test
    void ledgerContextPreventsCancelingAnotherOwnersLostRefundAndPreservesItsReceipt() throws Exception {
        UUID original = UUID.randomUUID(), operation = UUID.randomUUID();
        ledger.insert(original, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 10000,
                Transaction.Kind.EXPENSE);
        String context = ledgerContext(alice), url = "/api/ledger-operations/" + operation;
        String body = """
                {"action":"REFUND_CREATE","originalId":"%s","revision":0,"date":"2026-12-03","amountMinor":1}
                """.formatted(original);
        mvc.perform(put(url + "/refund").with(user(alice)).with(csrf()).header("X-Ledger-Context", context)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        String other = ledgerContext(bob);
        mvc.perform(put(url + "/cancel").with(user(bob)).with(csrf()).header("X-Ledger-Context", context))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(get(url).with(user(bob)).header("X-Ledger-Context", other)).andExpect(status().isNotFound());
        mvc.perform(get(url).with(user(bob)).header("X-Ledger-Context", context))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.status").doesNotExist());
        mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf()).header("X-Ledger-Context", context))
                .andExpect(status().isConflict());
        mvc.perform(get(url).with(user(alice)).header("X-Ledger-Context", context))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.action").value("REFUND_CREATE"));
        mvc.perform(put(url + "/refund").with(user(alice)).with(csrf()).header("X-Ledger-Context", context)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM manual_refunds WHERE original_id = ?", Integer.class, original));
    }

    @Test
    void ledgerContextBlocksBeforeReadingOrCreatingOperationsForAnotherSession() throws Exception {
        UUID original = UUID.randomUUID(), operation = UUID.randomUUID();
        ledger.insert(original, UUID.randomUUID(), bob, java.time.LocalDate.of(2026, 12, 1), "synthetic", 10000,
                Transaction.Kind.EXPENSE);
        String context = ledgerContext(alice), url = "/api/ledger-operations/" + operation;
        String body = """
                {"action":"REFUND_CREATE","originalId":"%s","revision":0,"date":"2026-12-03","amountMinor":1}
                """.formatted(original);
        for (String endpoint : new String[]{"/refund-commitment?createKey=true", "/refund",
                "/budget-reservation", "/category-reservation"}) {
            mvc.perform(put(url + endpoint).with(user(bob)).with(csrf()).header("X-Ledger-Context", context)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isPreconditionFailed());
        }
        for (String endpoint : new String[]{"/api/transactions?month=2026-12", url + "/category-reservation",
                url + "/budget-reservation"}) {
            mvc.perform(get(endpoint).with(user(bob)).header("X-Ledger-Context", context))
                    .andExpect(status().isPreconditionFailed());
        }
        mvc.perform(post("/api/transactions").with(user(bob)).with(csrf()).header("X-Ledger-Context", context)
                .header("Idempotency-Key", operation).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 23)))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(put("/api/manual-csv/" + operation).with(user(bob)).with(csrf())
                .header("X-Ledger-Context", context).contentType("text/csv").content("synthetic"))
                .andExpect(status().isPreconditionFailed());
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM account_commitment_keys WHERE owner_id = ?", Integer.class, bob));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM manual_refunds WHERE original_id = ?", Integer.class, original));
        mvc.perform(get(url).with(user(bob))).andExpect(status().isNotFound());
    }

    @Test
    void ledgerContextRejectsAmbiguousHeadersAndKeepsAuthenticationAndCsrfChecks() throws Exception {
        String context = ledgerContext(alice), url = "/api/ledger-operations/" + UUID.randomUUID();
        mvc.perform(get(url).header("X-Ledger-Context", context)).andExpect(status().isUnauthorized());
        mvc.perform(put(url + "/cancel").with(user(alice)).header("X-Ledger-Context", context))
                .andExpect(status().isForbidden());
        for (String invalid : new String[]{"", "invalid", context + "," + context, UUID.randomUUID().toString()}) {
            mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf()).header("X-Ledger-Context", invalid))
                    .andExpect(status().isPreconditionFailed());
        }
        mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf()).header("X-Ledger-Context", context, context))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(get(url).with(user(alice))).andExpect(status().isNotFound());
        mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf()).header("X-Ledger-Context", context))
                .andExpect(status().isNoContent());
        mvc.perform(get(url).with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));
    }

    @Test
    void durableLedgerOperationsAreIdempotentAndCancelable() throws Exception {
        UUID create = UUID.randomUUID(), edit = UUID.randomUUID(), delete = UUID.randomUUID(), canceled = UUID.randomUUID();
        String body = "{\"date\":\"2024-01-01\",\"description\":\"synthetic\",\"amountMinor\":100,\"kind\":\"EXPENSE\"}";
        var result = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", create).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        String transaction = new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get("/api/ledger-operations/" + create).with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPLIED"));
        mvc.perform(get("/api/ledger-operations/" + create).with(user(bob))).andExpect(status().isNotFound());
        String update = "{\"action\":\"EDIT\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"date\":\"2024-01-01\",\"description\":\"changed\",\"amountMinor\":200,\"kind\":\"EXPENSE\"}";
        String op = "/api/ledger-operations/" + edit;
        mvc.perform(put(op).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isNoContent());
        mvc.perform(put(op).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isNoContent());
        mvc.perform(put(op).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update.replace("200", "201"))).andExpect(status().isConflict());
        mvc.perform(put("/api/ledger-operations/" + canceled + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", canceled).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        String remove = "{\"action\":\"DELETE\",\"targetId\":\"" + transaction + "\",\"revision\":1}";
        mvc.perform(put("/api/ledger-operations/" + delete).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(remove)).andExpect(status().isNoContent());
        mvc.perform(put("/api/ledger-operations/" + delete).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(remove)).andExpect(status().isNoContent());
    }

    @Test
    void legacyBalanceKeepsCivilDateAndClearsItWithTheAmount() throws Exception {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        String path = "/api/accounts/" + account + "/balance";
        mvc.perform(put(path).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"date\":\"1582-10-10\",\"revision\":0}"))
                .andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(java.time.LocalDate.of(1582, 10, 10), jdbc.queryForObject(
                "SELECT balance_date FROM manual_accounts WHERE owner_id = ? AND id = ?", java.time.LocalDate.class, alice, account));
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceDate").value("1582-10-10")).andExpect(jsonPath("$[0].balanceMinor").value(0));
        mvc.perform(put(path).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":null,\"date\":null,\"revision\":1}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceDate").doesNotExist()).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN"));
    }

    @Test
    void durableBalanceKeepsCivilDateConsistentWithReceiptOnRetry() throws Exception {
        UUID account = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'WALLET')", account, alice);
        String body = """
                {"action":"ACCOUNT_BALANCE","accountId":"%s","revision":0,"amountMinor":-1,"date":"1582-10-11"}
                """.formatted(account);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put("/api/ledger-operations/" + operation + "/account").with(user(alice)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        }
        org.junit.jupiter.api.Assertions.assertEquals("1582-10-11", jdbc.queryForObject(
                "SELECT payload->>'date' FROM ledger_operations WHERE owner_id = ? AND id = ?", String.class, alice, operation));
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceDate").value("1582-10-11")).andExpect(jsonPath("$[0].balanceRevision").value(1));
        String clear = """
                {"action":"ACCOUNT_BALANCE","accountId":"%s","revision":1,"amountMinor":null,"date":null}
                """.formatted(account);
        mvc.perform(put("/api/ledger-operations/" + UUID.randomUUID() + "/account").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(clear)).andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceDate").doesNotExist()).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN"));
    }

    @Test
    void invoiceKeepsCivilDatesDistinctForRetryAndOverlap() throws Exception {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        String body = """
                {"cardId":"%s","periodStart":"1582-10-05","periodEnd":"1582-10-09","dueDate":"1582-10-14","totalMinor":null}
                """.formatted(card);
        String path = "/api/manual-invoices/" + invoice;
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put(path).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(put(path).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("1582-10-14", "1582-10-24"))).andExpect(status().isConflict());
        mvc.perform(put("/api/manual-invoices/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("1582-10-05", "1582-10-09")))
                .andExpect(status().isConflict());
        String later = """
                {"cardId":"%s","periodStart":"1582-10-15","periodEnd":"1582-10-19","dueDate":"1582-10-24","totalMinor":0}
                """.formatted(card);
        mvc.perform(put("/api/manual-invoices/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(later)).andExpect(status().isNoContent());
        mvc.perform(get("/api/manual-invoice-due").param("month", "1582-10").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoices.length()").value(2))
                .andExpect(jsonPath("$.invoices[0].periodStart").value("1582-10-05"))
                .andExpect(jsonPath("$.invoices[0].periodEnd").value("1582-10-09"))
                .andExpect(jsonPath("$.invoices[0].dueDate").value("1582-10-14"))
                .andExpect(jsonPath("$.invoices[1].dueDate").value("1582-10-24"));
    }

    @Test
    void invoicesDueInTheSameMonthKeepPurchasesAndPaymentsSeparate() {
        UUID card = UUID.randomUUID(), other = UUID.randomUUID(), bill = UUID.randomUUID(), empty = UUID.randomUUID();
        UUID purchase = UUID.randomUUID(), payment = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'Synthetic A'), (?, ?, 'Synthetic B')",
                card, alice, other, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) "
                + "VALUES (?, ?, ?, DATE '2026-11-01', DATE '2026-11-30', DATE '2026-12-06', 100), "
                + "(?, ?, ?, DATE '2026-11-01', DATE '2026-11-30', DATE '2026-12-06', NULL)",
                bill, alice, card, empty, alice, other);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) "
                + "VALUES (?, ?, DATE '2026-11-15', 'Synthetic', 100, 'CARD_PURCHASE'), "
                + "(?, ?, DATE '2026-12-06', 'Synthetic', 100, 'INVOICE_PAYMENT')", purchase, alice, payment, alice);
        manualInvoices.item(UUID.randomUUID(), new ManualInvoiceController.ItemInput(bill, purchase, 0L), () -> alice);
        manualInvoices.payment(UUID.randomUUID(), new ManualInvoiceController.ItemInput(bill, payment, 0L), () -> alice);
        var invoices = manualInvoices.list(() -> alice).invoices();
        assertEquals(2, invoices.size());
        var paid = invoices.stream().filter(i -> i.id().equals(bill)).findFirst().orElseThrow();
        var unknown = invoices.stream().filter(i -> i.id().equals(empty)).findFirst().orElseThrow();
        assertEquals(purchase, paid.items().getFirst().transactionId());
        assertEquals(payment, paid.payments().getFirst().transactionId());
        org.junit.jupiter.api.Assertions.assertNull(unknown.totalMinor());
        assertEquals(0, unknown.items().size());
        assertEquals(0, unknown.payments().size());
    }

    @Test
    void invoiceListsCivilDatesOfThePeriodPurchaseAndPayment() throws Exception {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID(), purchase = UUID.randomUUID(), payment = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date) "
                + "VALUES (?, ?, ?, DATE '1582-10-06', DATE '1582-10-10', DATE '1582-10-13')", invoice, alice, card);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) "
                + "VALUES (?, ?, DATE '1582-10-07', 'synthetic', 100, 'CARD_PURCHASE'), "
                + "(?, ?, DATE '1582-10-12', 'synthetic', 100, 'INVOICE_PAYMENT')", purchase, alice, payment, alice);
        manualInvoices.item(UUID.randomUUID(), new ManualInvoiceController.ItemInput(invoice, purchase, 0L), () -> alice);
        manualInvoices.payment(UUID.randomUUID(), new ManualInvoiceController.ItemInput(invoice, payment, 0L), () -> alice);
        mvc.perform(get("/api/manual-invoices").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoices[0].periodStart").value("1582-10-06"))
                .andExpect(jsonPath("$.invoices[0].periodEnd").value("1582-10-10"))
                .andExpect(jsonPath("$.invoices[0].dueDate").value("1582-10-13"))
                .andExpect(jsonPath("$.invoices[0].items[0].date").value("1582-10-07"))
                .andExpect(jsonPath("$.invoices[0].payments[0].date").value("1582-10-12"));
    }

    @Test
    void invoiceDueReportUsesOnlyExplicitDueDateAndOwner() throws Exception {
        UUID card = UUID.randomUUID(), secondCard = UUID.randomUUID(), first = UUID.randomUUID(), zero = UUID.randomUUID(), outside = UUID.randomUUID(), known = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic-two')", secondCard, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES (?, ?, ?, '2023-11-01', '2023-11-30', '2024-02-01', NULL), (?, ?, ?, '2023-12-01', '2023-12-31', '2024-02-29', 0), (?, ?, ?, '2024-01-01', '2024-01-31', '2024-03-01', 400)", first, alice, card, zero, alice, card, outside, alice, card);
        mvc.perform(get("/api/manual-invoice-due").param("month", "2024-02").with(user(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.invoices.length()").value(2)).andExpect(jsonPath("$.invoices[0].totalMinor").doesNotExist())
                .andExpect(jsonPath("$.invoices[1].totalMinor").value(0));
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES (?, ?, ?, '2023-11-01', '2023-11-30', '2024-02-01', 99999999999)", known, alice, secondCard);
        UUID tx1 = UUID.randomUUID(), tx2 = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE'), (?, ?, '2024-02-02', 'synthetic', 200, 'INVOICE_PAYMENT')", tx1, alice, tx2, alice);
        jdbc.update("INSERT INTO manual_invoice_items (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, 0)", UUID.randomUUID(), alice, first, tx1);
        jdbc.update("INSERT INTO manual_invoice_payments (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, 0)", UUID.randomUUID(), alice, first, tx2);
        mvc.perform(get("/api/manual-invoice-due").param("month", "2024-02").with(user(alice))).andExpect(jsonPath("$.invoices.length()").value(3))
                .andExpect(jsonPath("$.invoices[1].totalMinor").value(99999999999L));
        mvc.perform(get("/api/manual-invoice-due").param("month", "2024-02").with(user(bob))).andExpect(jsonPath("$.invoices.length()").value(0));
        mvc.perform(get("/api/manual-invoice-due").param("month", "9999-01").with(user(alice))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/manual-invoice-due").param("month", "2024-2").with(user(alice))).andExpect(status().isBadRequest());
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES (?, ?, ?, '9998-11-01', '9998-11-30', '9998-12-31', 1)", UUID.randomUUID(), alice, card);
        mvc.perform(get("/api/manual-invoice-due").param("month", "9998-12").with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.invoices.length()").value(1));
    }

    @Test
    void paymentAndCancellationAreSerializedAndLatePaymentCannotWin() throws Exception {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID(), transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date) VALUES (?, ?, ?, '2024-01-01', '2024-01-31', '2024-02-10')", invoice, alice, card);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-10', 'synthetic', 100, 'INVOICE_PAYMENT')", transaction, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var link = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { manualInvoices.payment(operation, new ManualInvoiceController.ItemInput(invoice, transaction, 0L), () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> { start.await(); try { manualInvoices.cancel(operation, () -> alice); return 204; } catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); } });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(link.get(15, java.util.concurrent.TimeUnit.SECONDS), cancel.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void paymentCannotBeClaimedByTwoInvoicesConcurrently() throws Exception {
        UUID card = UUID.randomUUID(), firstInvoice = UUID.randomUUID(), secondInvoice = UUID.randomUUID(), transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date) VALUES (?, ?, ?, '2024-01-01', '2024-01-31', '2024-02-10'), (?, ?, ?, '2024-02-01', '2024-02-29', '2024-03-10')", firstInvoice, alice, card, secondInvoice, alice, card);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-10', 'synthetic', 100, 'INVOICE_PAYMENT')", transaction, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> paymentStatus(firstInvoice, transaction, start);
            java.util.concurrent.Callable<Integer> second = () -> paymentStatus(secondInvoice, transaction, start);
            var one = pool.submit(first); var two = pool.submit(second); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    private int paymentStatus(UUID invoice, UUID transaction, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try { manualInvoices.payment(UUID.randomUUID(), new ManualInvoiceController.ItemInput(invoice, transaction, 0L), () -> alice); return 204; }
        catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
    }

    @Test
    void invoiceAcceptsMultipleExplicitPaymentsWithoutCreatingExpenses() throws Exception {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID(), link1 = UUID.randomUUID(), link2 = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date) VALUES (?, ?, ?, '2024-01-01', '2024-01-31', '2024-02-10')", invoice, alice, card);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-10', 'partial one', 30, 'INVOICE_PAYMENT'), (?, ?, '2024-02-11', 'partial two', 70, 'INVOICE_PAYMENT')", first, alice, second, alice);
        String body1 = "{\"invoiceId\":\"" + invoice + "\",\"transactionId\":\"" + first + "\",\"transactionRevision\":0}";
        String body2 = body1.replace(first.toString(), second.toString());
        UUID wrongType = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-10', 'synthetic', 30, 'CARD_PURCHASE')", wrongType, alice);
        mvc.perform(put("/api/manual-invoice-payments/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1.replace(first.toString(), wrongType.toString()))).andExpect(status().isConflict());
        mvc.perform(put("/api/manual-invoice-payments/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1.replace("\"transactionRevision\":0", "\"transactionRevision\":1"))).andExpect(status().isConflict());
        mvc.perform(put("/api/manual-invoice-payments/" + link1).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isNotFound());
        mvc.perform(put("/api/manual-invoice-payments/" + link1).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-invoice-payments/" + link1).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-invoice-payments/" + link2).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body2)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-invoice-payments/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isConflict());
        mvc.perform(get("/api/manual-invoices").with(user(alice))).andExpect(jsonPath("$.invoices[0].payments.length()").value(2)).andExpect(jsonPath("$.invoices[0].totalMinor").doesNotExist());
        mvc.perform(get("/api/transactions").param("month", "2024-02").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(30));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ledger.delete(first, alice));
        mvc.perform(delete("/api/manual-invoice-payments/" + link1).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/manual-invoice-payments/" + link1).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(first, alice));
    }

    @Test
    void cardCreationAndCancellationAreSerialized() throws Exception {
        UUID operation = UUID.randomUUID(); var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var create = pool.submit((java.util.concurrent.Callable<Integer>) () -> {
                start.await(); try { manualInvoices.card(operation, new ManualInvoiceController.CardInput("synthetic"), () -> alice); return 204; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> {
                start.await(); try { manualInvoices.cancel(operation, () -> alice); return 204; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(create.get(15, java.util.concurrent.TimeUnit.SECONDS), cancel.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void canceledCardAttemptCannotCommitLate() throws Exception {
        UUID operation = UUID.randomUUID();
        mvc.perform(put("/api/manual-finance-operations/" + operation + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/manual-finance-operations/" + operation).with(user(alice))).andExpect(jsonPath("$.status").value("CANCELED"));
        mvc.perform(put("/api/manual-cards/" + operation).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"synthetic\"}")).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_cards WHERE id = ?", Long.class, operation));
    }

    @Test
    void overlappingInvoicesForSameCardCannotRace() throws Exception {
        UUID card = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> invoiceStatus(card, java.time.LocalDate.of(2024, 1, 1), java.time.LocalDate.of(2024, 1, 31), start);
            java.util.concurrent.Callable<Integer> second = () -> invoiceStatus(card, java.time.LocalDate.of(2024, 1, 15), java.time.LocalDate.of(2024, 2, 14), start);
            var one = pool.submit(first); var two = pool.submit(second); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    private int invoiceStatus(UUID card, java.time.LocalDate from, java.time.LocalDate to, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try { manualInvoices.invoice(UUID.randomUUID(), new ManualInvoiceController.InvoiceInput(card, from, to, java.time.LocalDate.of(2024, 3, 10), null), () -> alice); return 204; }
        catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
    }

    @Test
    void invoiceItemLinksExistingPurchaseWithoutChangingExpense() throws Exception {
        UUID card = UUID.randomUUID(), invoice = UUID.randomUUID(), transaction = UUID.randomUUID(), item = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, 'synthetic')", card, alice);
        jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date) VALUES (?, ?, ?, '2024-01-01', '2024-01-31', '2024-02-10')", invoice, alice, card);
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-01-20', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        String body = "{\"invoiceId\":\"" + invoice + "\",\"transactionId\":\"" + transaction + "\",\"transactionRevision\":0}";
        String url = "/api/manual-invoice-items/" + item;
        mvc.perform(put(url).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-invoice-items/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(get("/api/manual-invoices").with(user(alice))).andExpect(jsonPath("$.invoices[0].items[0].id").value(item.toString()));
        mvc.perform(get("/api/transactions").param("month", "2024-01").with(user(alice))).andExpect(jsonPath("$.expensesMinor").value(100));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ledger.delete(transaction, alice));
        mvc.perform(delete(url).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete(url).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(transaction, alice));
    }

    @Test
    void manualInvoicePreservesUnknownAndZeroAndIsOwnerScoped() throws Exception {
        UUID card = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        String cardBody = "{\"name\":\"Synthetic card\"}";
        mvc.perform(put("/api/manual-cards/" + card).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cardBody)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-cards/" + card).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cardBody)).andExpect(status().isNoContent());
        String unknown = "{\"cardId\":\"" + card + "\",\"periodStart\":\"2026-01-01\",\"periodEnd\":\"2026-01-31\",\"dueDate\":\"2026-02-10\",\"totalMinor\":null}";
        mvc.perform(put("/api/manual-invoices/" + first).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unknown)).andExpect(status().isNotFound());
        mvc.perform(put("/api/manual-invoices/" + first).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unknown)).andExpect(status().isNoContent());
        mvc.perform(put("/api/manual-invoices/" + first).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unknown)).andExpect(status().isNoContent());
        String zero = unknown.replace("2026-01-01", "2026-02-01").replace("2026-01-31", "2026-02-28").replace("2026-02-10", "2026-03-10").replace("null", "0");
        mvc.perform(put("/api/manual-invoices/" + second).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero)).andExpect(status().isNoContent());
        mvc.perform(get("/api/manual-invoices").with(user(alice))).andExpect(jsonPath("$.invoices[0].totalMinor").doesNotExist()).andExpect(jsonPath("$.invoices[1].totalMinor").value(0));
        mvc.perform(get("/api/manual-invoices").with(user(bob))).andExpect(jsonPath("$.invoices.length()").value(0));
        mvc.perform(put("/api/manual-invoices/" + first).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(unknown.replace("null", "123"))).andExpect(status().isConflict());
        mvc.perform(put("/api/manual-invoices/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero.replace("\"totalMinor\":0", "\"totalMinor\":1.5"))).andExpect(status().isBadRequest());
        mvc.perform(put("/api/manual-invoices/" + UUID.randomUUID()).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(zero)).andExpect(status().isForbidden());
        UUID canceled = UUID.randomUUID();
        mvc.perform(put("/api/manual-finance-operations/" + canceled + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/manual-finance-operations/" + canceled).with(user(bob))).andExpect(status().isNotFound());
        mvc.perform(put("/api/manual-cards/" + canceled).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cardBody)).andExpect(status().isConflict());
        String overlapping = unknown.replace("2026-01-01", "2026-01-15").replace("2026-01-31", "2026-02-05");
        mvc.perform(put("/api/manual-invoices/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(overlapping)).andExpect(status().isConflict());
    }

    @Test
    void cancellationAndLateLinkAreSerializedByOperationId() throws Exception {
        UUID plan = UUID.randomUUID(), transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, '2024-01-31')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var link = pool.submit((java.util.concurrent.Callable<Integer>) () -> {
                start.await(); try { installmentLinks.link(operation, new InstallmentLinkController.Input(plan, 1L, transaction, 0L), () -> alice); return 204; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            });
            var cancel = pool.submit((java.util.concurrent.Callable<Integer>) () -> {
                start.await(); try { installmentLinks.cancel(operation, () -> alice); return 204; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(link.get(15, java.util.concurrent.TimeUnit.SECONDS), cancel.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void canceledInstallmentAttemptCannotLinkLate() throws Exception {
        UUID plan = UUID.randomUUID(), transaction = UUID.randomUUID(), operation = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, '2024-01-31')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        String url = "/api/installment-links/" + operation;
        String body = "{\"planId\":\"" + plan + "\",\"partNumber\":1,\"transactionId\":\"" + transaction + "\",\"transactionRevision\":0}";
        mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put(url + "/cancel").with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(url).with(user(alice))).andExpect(status().isOk()).andExpect(jsonPath("$.canceled").value(true));
        mvc.perform(get(url).with(user(bob))).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM installment_links WHERE id = ?", Long.class, operation));
    }

    @Test
    void concurrentDeleteAndLinkCannotLeaveALinkToDeletedTransaction() throws Exception {
        UUID plan = UUID.randomUUID(), transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, '2024-01-31')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        var start = new java.util.concurrent.CountDownLatch(1); var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var link = pool.submit((java.util.concurrent.Callable<Integer>) () -> linkStatus(plan, transaction, 1L, start));
            var delete = pool.submit((java.util.concurrent.Callable<Integer>) () -> {
                start.await();
                try { return ledger.delete(transaction, alice) ? 204 : 404; }
                catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
            });
            start.countDown();
            int linked = link.get(15, java.util.concurrent.TimeUnit.SECONDS), deleted = delete.get(15, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.jupiter.api.Assertions.assertTrue((linked == 204 && deleted == 409) || (linked == 404 && deleted == 204));
            org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM installment_links l JOIN manual_transactions t ON t.owner_id = l.owner_id AND t.id = l.manual_transaction_id WHERE l.owner_id = ? AND l.unlinked_at IS NULL AND t.deleted_at IS NOT NULL", Long.class, alice));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void competingInstallmentLinksCannotClaimOneTransaction() throws Exception {
        UUID plan = UUID.randomUUID(), transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 200, 2, '2024-01-31')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> linkStatus(plan, transaction, 1L, start);
            java.util.concurrent.Callable<Integer> second = () -> linkStatus(plan, transaction, 2L, start);
            var one = pool.submit(first); var two = pool.submit(second); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM installment_links WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL", Long.class, alice, transaction));
        } finally { pool.shutdownNow(); }
    }

    private int linkStatus(UUID plan, UUID transaction, Long number, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try { installmentLinks.link(UUID.randomUUID(), new InstallmentLinkController.Input(plan, number, transaction, 0L), () -> alice); return 204; }
        catch (org.springframework.web.server.ResponseStatusException error) { return error.getStatusCode().value(); }
    }

    @Test
    void concurrentFirstInstallmentReadsShareOwnerToken() throws Exception {
        String owner = "synthetic-" + UUID.randomUUID();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<UUID> read = () -> { start.await(); return installments.list(() -> owner).ownerToken(); };
            var one = pool.submit(read); var two = pool.submit(read); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void installmentLinkIsExplicitScopedIdempotentAndRemovedWithTransaction() throws Exception {
        UUID plan = UUID.randomUUID(), transaction = UUID.randomUUID(), request = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) VALUES (?, ?, ?, '{}'::jsonb, 'synthetic', 100, 1, '2024-01-31')", plan, alice, UUID.randomUUID());
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, ?, '2024-02-01', 'synthetic', 100, 'CARD_PURCHASE')", transaction, alice);
        String url = "/api/installment-links/" + request;
        String body = "{\"planId\":\"" + plan + "\",\"partNumber\":1,\"transactionId\":\"" + transaction + "\",\"transactionRevision\":0}";
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"transactionRevision\":0", "\"transactionRevision\":1"))).andExpect(status().isConflict());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"partNumber\":1", "\"partNumber\":1.5"))).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(put("/api/installment-links/" + UUID.randomUUID()).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"partNumber\":1", "\"partNumber\":2"))).andExpect(status().isConflict());
        mvc.perform(get("/api/installment-plans").with(user(alice))).andExpect(jsonPath("$.plans[0].parts[0].linkId").value(request.toString()));
        mvc.perform(delete(url).with(user(bob)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(delete(url).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete(url).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        UUID replacement = UUID.randomUUID();
        mvc.perform(put("/api/installment-links/" + replacement).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(delete(url).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/installment-plans").with(user(alice))).andExpect(jsonPath("$.plans[0].parts[0].linkId").value(replacement.toString()));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ledger.update(transaction, alice, 0, java.time.LocalDate.of(2024, 2, 1), "changed", 100, Transaction.Kind.CARD_PURCHASE));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ledger.delete(transaction, alice));
        mvc.perform(delete("/api/installment-links/" + replacement).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(transaction, alice));
        mvc.perform(get("/api/installment-plans").with(user(alice))).andExpect(jsonPath("$.plans[0].parts[0].linkId").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM installment_links WHERE id = ? AND unlinked_at IS NOT NULL", Long.class, replacement));
    }

    @Test
    void concurrentInstallmentCreatesWithSameKeyProduceOnePlan() throws Exception {
        UUID requestId = UUID.randomUUID();
        var input = new InstallmentController.Input("Synthetic", 100L, 3L, java.time.LocalDate.of(2024, 1, 31), null, null);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<UUID> create = () -> { start.await(); return installments.create(input, requestId, () -> alice).getBody().id(); };
            var one = pool.submit(create); var two = pool.submit(create); start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM installment_plans WHERE owner_id = ? AND request_id = ?", Long.class, alice, requestId));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void installmentDatesUseTheCivilCalendarForBothPlanAndLinkedPurchase() throws Exception {
        var day = LocalDate.of(1582, 10, 10);
        var input = new InstallmentController.Input("Synthetic", 90L, 3L, day, null, null);
        UUID plan = installments.create(input, UUID.randomUUID(), () -> alice).getBody().id();
        UUID purchase = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) "
                + "VALUES (?, ?, DATE '1582-10-12', 'synthetic', 30, 'CARD_PURCHASE')", purchase, alice);
        installmentLinks.link(UUID.randomUUID(), new InstallmentLinkController.Input(plan, 1L, purchase, 0L), () -> alice);
        assertEquals(day, jdbc.queryForObject("SELECT first_date FROM installment_plans WHERE owner_id = ? AND id = ?",
                LocalDate.class, alice, plan));
        mvc.perform(get("/api/installment-plans").with(user(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[0].firstDate").value("1582-10-10"))
                .andExpect(jsonPath("$.plans[0].parts[0].transactionDate").value("1582-10-12"))
                .andExpect(jsonPath("$.plans[0].parts[1].referenceDate").value("1582-11-10"));
    }

    @Test
    void installmentPlanRejectsAnUnrepresentableLastMonthWithoutSaving() throws Exception {
        mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":"Synthetic","totalMinor":2,"count":2,"firstDate":"+999999999-12-31"}
                        """)).andExpect(status().isBadRequest());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM installment_plans WHERE owner_id = ?", Integer.class, alice));
    }

    @Test
    void installmentExtremesKeepEveryCentAndLinkOnlyTheChosenPart() {
        var minimum = new InstallmentController.Input("Small", 1L, 1L, LocalDate.of(1, 1, 1), null, null);
        var maximum = new InstallmentController.Input("x".repeat(120), 99_999_999_999L, 120L,
                LocalDate.of(9989, 1, 31), null, null);
        UUID small = installments.create(minimum, UUID.randomUUID(), () -> alice).getBody().id();
        UUID large = installments.create(maximum, UUID.randomUUID(), () -> alice).getBody().id();
        UUID purchase = UUID.randomUUID(), link = UUID.randomUUID();
        ledger.insert(purchase, UUID.randomUUID(), alice, LocalDate.of(9998, 12, 31),
                "Synthetic", 833_333_333L, Transaction.Kind.CARD_PURCHASE);
        installmentLinks.link(link, new InstallmentLinkController.Input(large, 120L, purchase, 0L), () -> alice);
        var plans = installments.list(() -> alice).plans();
        var first = plans.stream().filter(p -> p.id().equals(small)).findFirst().orElseThrow();
        assertEquals(java.util.List.of(new InstallmentController.Part(1, 1L, minimum.firstDate(), null, null, null, null)),
                first.parts());
        var parts = plans.stream().filter(p -> p.id().equals(large)).findFirst().orElseThrow().parts();
        assertEquals(120, parts.size());
        assertEquals(99_999_999_999L, parts.stream().mapToLong(InstallmentController.Part::amountMinor).sum());
        assertEquals(LocalDate.of(9989, 2, 28), parts.get(1).referenceDate());
        assertEquals(LocalDate.of(9989, 3, 31), parts.get(2).referenceDate());
        assertEquals(LocalDate.of(9998, 12, 31), parts.getLast().referenceDate());
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            assertEquals(i + 1, part.number());
            assertEquals(i < 39 ? 833_333_334L : 833_333_333L, part.amountMinor());
            assertEquals(i == 119 ? link : null, part.linkId());
        }
    }

    @Test
    void installmentUnlinkHoldsThePurchaseUntilCommit() {
        var date = LocalDate.of(2026, 6, 30);
        var input = new InstallmentController.Input("Purchase", 100L, 1L, date, null, null);
        UUID plan = installments.create(input, UUID.randomUUID(), () -> alice).getBody().id();
        UUID purchase = UUID.randomUUID(), link = UUID.randomUUID();
        ledger.insert(purchase, UUID.randomUUID(), alice, date, "Synthetic", 100L, Transaction.Kind.CARD_PURCHASE);
        installmentLinks.link(link, new InstallmentLinkController.Input(plan, 1L, purchase, 0L), () -> alice);
        var observer = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        observer.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        String query = "SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? FOR UPDATE SKIP LOCKED";
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            installmentLinks.unlink(link, () -> alice);
            var available = observer.execute(other -> jdbc.queryForList(query, UUID.class, alice, purchase));
            assertEquals(java.util.List.of(), available);
        });
        assertEquals(java.util.List.of(purchase), jdbc.queryForList(query, UUID.class, alice, purchase));
    }

    @Test
    void installmentPlansAreProjectedOwnerScopedAndIdempotent() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = "{\"name\":\"Synthetic purchase\",\"totalMinor\":100,\"count\":3,\"firstDate\":\"2024-01-31\"}";
        var response = mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get("/api/installment-plans").with(user(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[0].parts[0].amountMinor").value(34))
                .andExpect(jsonPath("$.plans[0].parts[1].referenceDate").value("2024-02-29"))
                .andExpect(jsonPath("$.plans[0].parts[2].referenceDate").value("2024-03-31"));
        mvc.perform(get("/api/installment-plans").with(user(bob))).andExpect(jsonPath("$.plans.length()").value(0));
        String aliceToken = new com.fasterxml.jackson.databind.ObjectMapper().readTree(mvc.perform(get("/api/installment-plans").with(user(alice))).andReturn().getResponse().getContentAsString()).get("ownerToken").asText();
        String bobToken = new com.fasterxml.jackson.databind.ObjectMapper().readTree(mvc.perform(get("/api/installment-plans").with(user(bob))).andReturn().getResponse().getContentAsString()).get("ownerToken").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(aliceToken, bobToken);
        mvc.perform(get("/api/installment-plans").with(user(alice))).andExpect(jsonPath("$.ownerToken").value(aliceToken));
        mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("100", "101"))).andExpect(status().isConflict());
        mvc.perform(post("/api/installment-plans").with(user(alice)).header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("100", "1.5"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/installment-plans").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
    }

    @Test
    void recurrenceExtremesKeepInclusiveDatesAndReturnTheStoredEndMonth() throws Exception {
        var minimum = new RecurrenceController.RuleInput("y".repeat(120), "INCOME", 1L, 1L, "0001-01", "9998-12", null, null);
        UUID id = recurrences.create(minimum, UUID.randomUUID(), () -> alice).getBody().id();
        for (String month : java.util.List.of("0001-01", "9998-12")) {
            mvc.perform(get("/api/recurrences").param("month", month).with(user(alice)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rules[0].kind").value("INCOME"))
                    .andExpect(jsonPath("$.rules[0].amountMinor").value(1))
                    .andExpect(jsonPath("$.rules[0].startMonth").value("0001-01"))
                    .andExpect(jsonPath("$.rules[0].endMonth").value("9998-12"))
                    .andExpect(jsonPath("$.rules[0].forecastDate").value(month + "-01"));
        }
        var maximum = new RecurrenceController.RuleInput("Synthetic", "EXPENSE", 99_999_999_999L, 31L,
                "2025-02", null, true, 0L);
        recurrences.update(id, maximum, () -> alice);
        var february = recurrences.list("2025-02", () -> alice).rules().getFirst();
        assertEquals(99_999_999_999L, february.amountMinor());
        org.junit.jupiter.api.Assertions.assertNull(february.endMonth());
        assertEquals(LocalDate.of(2025, 2, 28), february.forecastDate());
        assertEquals(LocalDate.of(2025, 3, 31), recurrences.list("2025-03", () -> alice).rules().getFirst().forecastDate());
    }

    @Test
    void concurrentRecurrenceChangesRequireCurrentRevision() throws Exception {
        var input = new RecurrenceController.RuleInput("Synthetic", "EXPENSE", 100L, 31L, "2024-01", null, null, null);
        UUID id = recurrences.create(input, UUID.randomUUID(), () -> alice).getBody().id();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> recurrenceUpdateStatus(id, 101L, start);
            java.util.concurrent.Callable<Integer> second = () -> recurrenceUpdateStatus(id, 102L, start);
            var one = pool.submit(first);
            var two = pool.submit(second);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409), java.util.Set.of(
                    one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
    }

    private int recurrenceUpdateStatus(UUID id, Long amount, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            recurrences.update(id, new RecurrenceController.RuleInput("Synthetic", "EXPENSE", amount, 31L,
                    "2024-01", null, true, 0L), () -> alice);
            return 204;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    @Test
    void recurrenceForecastIsOwnerScopedIdempotentAndUsesCurrentRules() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = "{\"name\":\"Synthetic rent\",\"kind\":\"EXPENSE\",\"amountMinor\":12345,\"day\":31,\"startMonth\":\"2024-01\",\"endMonth\":\"2024-03\"}";
        var created = mvc.perform(post("/api/recurrences").with(user(alice)).with(csrf())
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(created.getResponse().getContentAsString()).get("id").asText();
        for (String[] period : new String[][] {{"2024-01", "2024-01-31"}, {"2024-02", "2024-02-29"}, {"2024-03", "2024-03-31"}}) {
            mvc.perform(get("/api/recurrences").param("month", period[0]).with(user(alice)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rules[0].forecastDate").value(period[1]));
        }
        mvc.perform(get("/api/recurrences").param("month", "2024-04").with(user(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rules[0].forecastDate").doesNotExist());
        mvc.perform(get("/api/recurrences").param("month", "2024-02").with(user(bob)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rules.length()").value(0));
        String update = "{\"name\":\"Synthetic updated\",\"kind\":\"EXPENSE\",\"amountMinor\":200,\"day\":15,\"startMonth\":\"2024-01\",\"endMonth\":\"2024-03\",\"active\":true,\"revision\":0}";
        mvc.perform(put("/api/recurrences/" + id).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isNotFound());
        mvc.perform(put("/api/recurrences/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isNoContent());
        mvc.perform(put("/api/recurrences/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isConflict());
        mvc.perform(get("/api/recurrences").param("month", "2024-02").with(user(alice)))
                .andExpect(jsonPath("$.rules[0].forecastDate").value("2024-02-15")).andExpect(jsonPath("$.rules[0].amountMinor").value(200));
        mvc.perform(post("/api/recurrences").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(post("/api/recurrences").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("12345", "12346"))).andExpect(status().isConflict());
        mvc.perform(post("/api/recurrences").with(user(alice)).header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/recurrences").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("12345", "1.5"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/recurrences").param("month", "9999-01").with(user(alice))).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Long.class, alice));
    }

    @Test
    void concurrentBudgetUpdatesCannotOverwriteEachOther() throws Exception {
        UUID category = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        budgets.save("2026-12", category, new BudgetController.BudgetInput(0L, null), () -> alice);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> budgetStatus(category, 100L, start);
            java.util.concurrent.Callable<Integer> second = () -> budgetStatus(category, 200L, start);
            var one = pool.submit(first);
            var two = pool.submit(second);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409),
                    java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject(
                    "SELECT revision FROM monthly_category_budgets WHERE owner_id = ? AND category_id = ?", Long.class, alice, category));
        } finally {
            pool.shutdownNow();
        }
    }

    private int budgetStatus(UUID category, Long amount, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            budgets.save("2026-12", category, new BudgetController.BudgetInput(amount, 0L), () -> alice);
            return 204;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    @Test
    void budgetsAreMonthlyOwnerScopedAndKeepZeroDistinctFromAbsent() throws Exception {
        UUID parent = UUID.randomUUID(), child = UUID.randomUUID(), transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'Casa')", parent, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name, parent_id) VALUES (?, ?, 'Água', ?)", child, alice, parent);
        ledger.insert(transaction, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1200,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("UPDATE manual_transactions SET category_id = ? WHERE id = ?", child, transaction);
        String url = "/api/budgets/2026-12/" + child;
        mvc.perform(put(url).with(user(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"revision\":null}")).andExpect(status().isForbidden());
        mvc.perform(put(url).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"revision\":null}")).andExpect(status().isNotFound());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"revision\":null}")).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"revision\":null}")).andExpect(status().isConflict());
        String response = mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expensesMinor").value(1200))
                .andReturn().getResponse().getContentAsString();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response);
        boolean zero = false, absent = false;
        for (var budget : json.get("budgets")) {
            if (child.toString().equals(budget.get("categoryId").asText())) zero = budget.get("amountMinor").longValue() == 0 && budget.get("revision").longValue() == 0;
            if (parent.toString().equals(budget.get("categoryId").asText())) absent = budget.get("amountMinor").isNull() && budget.get("revision").isNull();
        }
        org.junit.jupiter.api.Assertions.assertTrue(zero && absent);
        mvc.perform(get("/api/transactions").with(user(bob)).param("month", "2026-12"))
                .andExpect(jsonPath("$.budgets.length()").value(0));
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":-1,\"revision\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":1.5,\"revision\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":null,\"revision\":0}")).andExpect(status().isNoContent());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":100,\"revision\":0}")).andExpect(status().isConflict());
        mvc.perform(put(url).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":100,\"revision\":1}")).andExpect(status().isNoContent());
        String parentUrl = "/api/budgets/2026-12/" + parent;
        mvc.perform(put(parentUrl).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":100,\"revision\":null}")).andExpect(status().isNoContent());
        mvc.perform(put(parentUrl).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":null,\"revision\":0}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/" + child + "/parent").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":null}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/categories/" + parent).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2027-01"))
                .andExpect(jsonPath("$.budgets[?(@.categoryId == '" + child + "')].amountMinor").value(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.nullValue())));
    }

    @Test
    void monthlyAccountReportAttributesPriorMonthRefundsToTheOriginalAccount() throws Exception {
        UUID wallet = UUID.randomUUID(), bank = UUID.randomUUID(), other = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (owner_id, id, name, kind) VALUES "
                + "(?, ?, 'Carteira', 'WALLET'), (?, ?, 'Conta', 'ACCOUNT'), (?, ?, 'Outra', 'ACCOUNT')",
                alice, wallet, alice, bank, bob, other);
        UUID previous = UUID.randomUUID(), purchase = UUID.randomUUID(), removed = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (owner_id, id, occurred_on, description, amount_minor, kind, account_id) VALUES "
                + "(?, ?, '2025-12-31', 'prior', 120, 'CARD_PURCHASE', ?), "
                + "(?, ?, '2026-01-01', 'purchase', 45, 'CARD_PURCHASE', ?), "
                + "(?, ?, '2026-01-31', 'cash', 55, 'EXPENSE', ?), "
                + "(?, ?, '2026-01-31', 'unassigned', 10, 'EXPENSE', NULL), "
                + "(?, ?, '2026-01-31', 'removed', 15, 'EXPENSE', ?), "
                + "(?, ?, '2026-02-01', 'later', 16, 'EXPENSE', ?), "
                + "(?, ?, '2026-01-01', 'private', 250, 'EXPENSE', ?)",
                alice, previous, bank, alice, purchase, wallet, alice, UUID.randomUUID(), wallet,
                alice, UUID.randomUUID(), alice, removed, bank, alice, UUID.randomUUID(), bank, bob, UUID.randomUUID(), other);
        ledger.delete(removed, alice);
        var date = java.time.LocalDate.of(2026, 1, 1);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", previous, 0L, date, 60L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", purchase, 0L, date, 45L, null), () -> alice);
        UUID reversed = UUID.randomUUID();
        refundService.apply(reversed, new RefundService.Input("REFUND_CREATE", previous, 0L, date, 15L, null), () -> alice);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_DELETE", null, null, null, null, reversed), () -> alice);
        jdbc.update("UPDATE manual_accounts SET name = 'Conta atual' WHERE owner_id = ? AND id = ?", alice, bank);

        String body = mvc.perform(get("/api/transactions?month=2026-01").with(user(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.expensesMinor").value(5))
                .andExpect(jsonPath("$.expensesByAccount.length()").value(3))
                .andExpect(jsonPath("$.refunds[*].accountId").isEmpty())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        var groups = new java.util.HashMap<String, Long>();
        long sum = 0;
        for (var group : json.get("expensesByAccount")) {
            String key = group.get("accountId").asText() + "/" + group.get("accountName").asText() + "/" + group.get("accountKind").asText();
            groups.put(key, group.get("amountMinor").longValue());
            sum = Math.addExact(sum, group.get("amountMinor").longValue());
        }
        org.junit.jupiter.api.Assertions.assertEquals(json.get("expensesMinor").longValue(), sum);
        org.junit.jupiter.api.Assertions.assertEquals(java.util.Map.of(
                wallet + "/Carteira/WALLET", 55L, bank + "/Conta atual/ACCOUNT", -60L, "null/null/null", 10L), groups);
        mvc.perform(get("/api/transactions?month=2026-01").with(user(bob)))
                .andExpect(jsonPath("$.expensesByAccount.length()").value(1))
                .andExpect(jsonPath("$.expensesByAccount[0].accountId").value(other.toString()))
                .andExpect(jsonPath("$.expensesByAccount[0].amountMinor").value(250));
    }

    @Test
    void monthlyAccountReportDistinguishesOffsettingEventsFromNoExpenses() throws Exception {
        for (var kind : java.util.List.of(Transaction.Kind.INCOME, Transaction.Kind.OWN_TRANSFER,
                Transaction.Kind.INVOICE_PAYMENT, Transaction.Kind.INVESTMENT_MOVEMENT)) {
            ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 1, 1), "synthetic", 42, kind);
        }
        mvc.perform(get("/api/transactions?month=2026-01").with(user(alice)))
                .andExpect(jsonPath("$.expensesByAccount.length()").value(0));
        UUID original = UUID.randomUUID();
        var date = java.time.LocalDate.of(2026, 1, 31);
        ledger.insert(original, UUID.randomUUID(), alice, date, "synthetic", 100, Transaction.Kind.EXPENSE);
        refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", original, 0L, date, 100L, null), () -> alice);
        mvc.perform(get("/api/transactions?month=2026-01").with(user(alice)))
                .andExpect(jsonPath("$.expensesByAccount.length()").value(1))
                .andExpect(jsonPath("$.expensesByAccount[0].accountId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.expensesByAccount[0].amountMinor").value(0));
    }

    @Test
    void monthlyAccountReportKeepsOneSnapshotAcrossAConcurrentRenameAndRefund() {
        UUID bank = UUID.randomUUID(), purchase = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (owner_id, id, name, kind) VALUES (?, ?, 'Inicial', 'ACCOUNT')", alice, bank);
        jdbc.update("INSERT INTO manual_transactions (owner_id, id, occurred_on, description, amount_minor, kind, account_id) "
                + "VALUES (?, ?, '2026-01-01', 'purchase', 100, 'CARD_PURCHASE', ?)", alice, purchase, bank);
        var writer = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        writer.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var reader = new LedgerRepository(jdbc) {
            @Override public java.util.List<Entry> findMonth(String owner, java.time.YearMonth period) {
                var rows = super.findMonth(owner, period);
                writer.executeWithoutResult(status -> {
                    jdbc.update("UPDATE manual_accounts SET name = 'Nova' WHERE owner_id = ? AND id = ?", alice, bank);
                    refundService.apply(UUID.randomUUID(), new RefundService.Input("REFUND_CREATE", purchase, 0L,
                            java.time.LocalDate.of(2026, 1, 2), 80L, null), () -> alice);
                });
                return rows;
            }
        };
        var before = new LedgerController(reader, jdbc, transactionManager).month("2026-01", () -> alice);
        var after = ledgerController.month("2026-01", () -> alice);
        org.junit.jupiter.api.Assertions.assertEquals(100, before.expensesMinor());
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(new LedgerController.AccountExpense(bank, "Inicial", "ACCOUNT", 100)),
                before.expensesByAccount());
        org.junit.jupiter.api.Assertions.assertEquals(20, after.expensesMinor());
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(new LedgerController.AccountExpense(bank, "Nova", "ACCOUNT", 20)),
                after.expensesByAccount());
    }

    @Test
    void monthlyCategoryReportMatchesTotalsAndPreservesOwnerAndMonth() throws Exception {
        UUID parent = UUID.randomUUID(), child = UUID.randomUUID(), direct = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'Casa')", parent, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name, parent_id) VALUES (?, ?, 'Água', ?)", child, alice, parent);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'Transporte')", direct, alice);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID(), removed = UUID.randomUUID();
        ledger.insert(first, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1200,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(second, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 31), "synthetic", 3400,
                br.com.acompanhamento.domain.Transaction.Kind.CARD_PURCHASE);
        ledger.insert(third, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 15), "synthetic", 500,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(removed, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 15), "synthetic", 900,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 2), "synthetic", 700,
                br.com.acompanhamento.domain.Transaction.Kind.INVOICE_PAYMENT);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 2), "synthetic", 800,
                br.com.acompanhamento.domain.Transaction.Kind.OWN_TRANSFER);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 2), "synthetic", 1100,
                br.com.acompanhamento.domain.Transaction.Kind.INVESTMENT_MOVEMENT);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 2), "synthetic", 600,
                br.com.acompanhamento.domain.Transaction.Kind.INCOME);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), alice, java.time.LocalDate.of(2027, 1, 1), "synthetic", 10000,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(UUID.randomUUID(), UUID.randomUUID(), bob, java.time.LocalDate.of(2026, 12, 1), "synthetic", 20000,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("UPDATE manual_transactions SET category_id = ? WHERE id = ?", child, first);
        jdbc.update("UPDATE manual_transactions SET category_id = ? WHERE id = ?", parent, second);
        jdbc.update("UPDATE manual_transactions SET category_id = ? WHERE id = ?", direct, removed);
        ledger.delete(removed, alice);
        jdbc.update("UPDATE manual_categories SET name = 'Casa atual' WHERE id = ?", parent);
        String response = mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expensesMinor").value(5100))
                .andExpect(jsonPath("$.incomeMinor").value(600)).andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.expensesByCategory.length()").value(3)).andReturn().getResponse().getContentAsString();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response);
        long total = 0;
        boolean uncategorized = false, subcategory = false, directParent = false;
        for (var group : json.get("expensesByCategory")) {
            total = Math.addExact(total, group.get("amountMinor").longValue());
            if (group.get("categoryId").isNull()) uncategorized = group.get("amountMinor").longValue() == 500;
            if (child.toString().equals(group.get("categoryId").asText())) {
                subcategory = group.get("parentName").asText().equals("Casa atual") && group.get("amountMinor").longValue() == 1200;
            }
            if (parent.toString().equals(group.get("categoryId").asText())) directParent = group.get("amountMinor").longValue() == 3400;
        }
        org.junit.jupiter.api.Assertions.assertEquals(5100, total);
        org.junit.jupiter.api.Assertions.assertTrue(uncategorized && subcategory && directParent);
        mvc.perform(get("/api/transactions").with(user(bob)).param("month", "2026-12"))
                .andExpect(jsonPath("$.expensesMinor").value(20000))
                .andExpect(jsonPath("$.expensesByCategory.length()").value(1));
    }

    @Test
    void omissionDoesNotRemoveAccountCategoryOrParent() throws Exception {
        UUID transaction = UUID.randomUUID(), account = UUID.randomUUID(), category = UUID.randomUUID(), parent = UUID.randomUUID();
        ledger.insert(transaction, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'parent')", parent, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name, parent_id) VALUES (?, ?, 'child', ?)", category, alice, parent);
        jdbc.update("UPDATE manual_transactions SET account_id = ?, category_id = ? WHERE id = ?", account, category, transaction);
        mvc.perform(put("/api/categories/transaction/" + transaction).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/transaction/" + transaction).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/categories/" + category + "/parent").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/categories/" + category + "/parent").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("null")).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(account, jdbc.queryForObject("SELECT account_id FROM manual_transactions WHERE id = ?", UUID.class, transaction));
        org.junit.jupiter.api.Assertions.assertEquals(category, jdbc.queryForObject("SELECT category_id FROM manual_transactions WHERE id = ?", UUID.class, transaction));
        org.junit.jupiter.api.Assertions.assertEquals(parent, jdbc.queryForObject("SELECT parent_id FROM manual_categories WHERE id = ?", UUID.class, category));
        mvc.perform(put("/api/categories/" + category + "/parent").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"parentId\":null}")).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT parent_id FROM manual_categories WHERE id = ?", UUID.class, category));
    }

    @Test
    void integerFieldsRejectFractionalAndStringValuesWithoutChangingTransactions() throws Exception {
        UUID transaction = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        ledger.insert(transaction, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, 'synthetic', 'ACCOUNT')", account, alice);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, 'synthetic')", category, alice);
        for (String invalid : new String[] {"1.5", "1e0", "\"100\"", "true", "9223372036854775808"}) {
            String creation = "{\"date\":\"2026-12-01\",\"description\":\"synthetic\",\"amountMinor\":" + invalid + ",\"kind\":\"EXPENSE\"}";
            mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON).content(creation)).andExpect(status().isBadRequest());
            String editAmount = "{\"date\":\"2026-12-01\",\"description\":\"synthetic\",\"amountMinor\":" + invalid + ",\"kind\":\"EXPENSE\",\"revision\":0}";
            mvc.perform(put("/api/transactions/" + transaction).with(user(alice)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(editAmount)).andExpect(status().isBadRequest());
        }
        for (String invalid : new String[] {"0.5", "0e0", "\"0\"", "true", "9223372036854775808"}) {
            String edit = "{\"date\":\"2026-12-01\",\"description\":\"synthetic\",\"amountMinor\":100,\"kind\":\"EXPENSE\",\"revision\":" + invalid + "}";
            mvc.perform(put("/api/transactions/" + transaction).with(user(alice)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isBadRequest());
            mvc.perform(put("/api/categories/transaction/" + transaction).with(user(alice)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":\"" + category + "\",\"revision\":" + invalid + "}"))
                    .andExpect(status().isBadRequest());
            mvc.perform(put("/api/accounts/transaction/" + transaction).with(user(alice)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":\"" + account + "\",\"revision\":" + invalid + "}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(put("/api/categories/transaction/" + transaction).with(user(bob)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":null,\"revision\":0}")).andExpect(status().isNotFound());
        mvc.perform(put("/api/accounts/transaction/" + transaction).with(user(alice))
                .contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":null,\"revision\":0}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/accounts/transaction/" + transaction).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":null,\"revision\":0}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/transaction/" + transaction).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":null,\"revision\":1}")).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(100L, jdbc.queryForObject(
                "SELECT amount_minor FROM manual_transactions WHERE id = ?", Long.class, transaction));
    }

    @Test
    void manualBalanceDistinguishesUnknownZeroAndNegative() throws Exception {
        String accountJson = mvc.perform(post("/api/accounts").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Carteira\",\"kind\":\"WALLET\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(accountJson, "$.id");
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$[0].balanceMinor").doesNotExist());
        String zero = "{\"amountMinor\":0,\"date\":\"2026-12-01\",\"revision\":0}";
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(zero))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceStatus").value("MANUAL"))
                .andExpect(jsonPath("$[0].balanceMinor").value(0)).andExpect(jsonPath("$[0].balanceDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].currency").value("BRL"));
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":-1250,\"date\":\"2026-11-30\",\"revision\":1}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceMinor").value(-1250));
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":100000000000,\"date\":\"2026-12-01\",\"revision\":2}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":0,\"date\":null,\"revision\":2}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":2}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":1.5,\"date\":\"2026-12-01\",\"revision\":2}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":\"10\",\"date\":\"2026-12-01\",\"revision\":2}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":10,\"date\":\"2026-12-01\",\"revision\":2.5}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceMinor").value(-1250));
        mvc.perform(put("/api/accounts/" + id + "/balance").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\":null,\"date\":null,\"revision\":2}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$[0].balanceRevision").value(3));
    }

    @Test
    void concurrentManualBalanceUpdatesRespectRevision() throws Exception {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT')", id, alice, "synthetic");
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> first = () -> updateBalance(id, 100L, start);
            java.util.concurrent.Callable<Integer> second = () -> updateBalance(id, -100L, start);
            var one = pool.submit(first);
            var two = pool.submit(second);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409),
                    java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
    }

    private int updateBalance(UUID id, Long amount, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            accounts.updateBalance(id, new AccountController.BalanceInput(amount, java.time.LocalDate.of(2026, 12, 1), 0L), () -> alice);
            return 204;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    @Test
    void accountsAreOwnerScopedAndPreserveCreationRetry() throws Exception {
        mvc.perform(post("/api/accounts").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("null"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/accounts/transaction/" + UUID.randomUUID()).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("null")).andExpect(status().isBadRequest());
        String key = UUID.randomUUID().toString();
        String original = entry("EXPENSE", 1250);
        String transaction = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf())
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(transaction, "$.id");
        String result = mvc.perform(post("/api/accounts").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Carteira\",\"kind\":\"WALLET\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String account = com.jayway.jsonpath.JsonPath.read(result, "$.id");
        mvc.perform(get("/api/accounts").with(user(alice))).andExpect(jsonPath("$[0].balanceStatus").value("UNKNOWN"));
        String assignment = "{\"accountId\":\"" + account + "\",\"revision\":0}";
        String other = mvc.perform(post("/api/transactions").with(user(bob)).with(csrf())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String bobId = com.jayway.jsonpath.JsonPath.read(other, "$.id");
        mvc.perform(get("/api/accounts").with(user(bob))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put("/api/accounts/transaction/" + id).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/accounts/transaction/" + bobId).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/accounts/transaction/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isNoContent());
        mvc.perform(put("/api/accounts/transaction/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(jsonPath("$.transactions[0].accountId").value(account));
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(jsonPath("$.id").value(id));
        mvc.perform(delete("/api/accounts/" + account).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/" + account).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bolsa\",\"kind\":\"WALLET\"}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/accounts/transaction/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountId\":null,\"revision\":1}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/accounts/" + account).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void concurrentAccountAssignmentsRespectRevision() throws Exception {
        UUID transaction = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        ledger.insert(transaction, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, 'ACCOUNT'), (?, ?, ?, 'WALLET')",
                first, alice, "first", second, alice, "second");
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> assignFirst = () -> assignAccount(transaction, first, start);
            java.util.concurrent.Callable<Integer> assignSecond = () -> assignAccount(transaction, second, start);
            var one = pool.submit(assignFirst);
            var two = pool.submit(assignSecond);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409),
                    java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
    }

    private int assignAccount(UUID transaction, UUID account, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            accounts.assign(transaction, new AccountController.Assignment(account, 0L), () -> alice);
            return 204;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    @Test
    void categoryHierarchyRejectsCyclesAndOtherOwners() throws Exception {
        String root = mvc.perform(post("/api/categories").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Casa\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String rootId = com.jayway.jsonpath.JsonPath.read(root, "$.id");
        String child = mvc.perform(post("/api/categories").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Água\",\"parentId\":\"" + rootId + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String childId = com.jayway.jsonpath.JsonPath.read(child, "$.id");
        UUID transactionId = UUID.randomUUID();
        ledger.insert(transactionId, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1),
                "synthetic", 123, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        mvc.perform(put("/api/categories/transaction/" + transactionId).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoryId\":\"" + childId + "\",\"revision\":0}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/" + rootId).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Casa alterada\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(jsonPath("$.transactions[0].categoryId").value(childId));
        mvc.perform(get("/api/categories").with(user(alice))).andExpect(jsonPath("$[?(@.id == '" + childId + "')].parentId").value(org.hamcrest.Matchers.hasItem(rootId)));
        mvc.perform(post("/api/categories").with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Outro\",\"parentId\":\"" + rootId + "\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/categories").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Fundo\",\"parentId\":\"" + childId + "\"}")).andExpect(status().isConflict());
        mvc.perform(put("/api/categories/" + rootId + "/parent").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":\"" + childId + "\"}")).andExpect(status().isConflict());
        mvc.perform(put("/api/categories/" + childId + "/parent").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":\"" + childId + "\"}")).andExpect(status().isConflict());
        mvc.perform(delete("/api/categories/" + rootId).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/categories/" + childId + "/parent").with(user(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":null}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/categories/" + childId + "/parent").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":null}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/categories/" + rootId).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void concurrentParentChangesCannotCreateCycle() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, ?), (?, ?, ?)",
                first, alice, "first", second, alice, "second");
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> one = () -> parentStatus(first, second, start);
            java.util.concurrent.Callable<Integer> two = () -> parentStatus(second, first, start);
            var firstResult = pool.submit(one);
            var secondResult = pool.submit(two);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409),
                    java.util.Set.of(firstResult.get(15, java.util.concurrent.TimeUnit.SECONDS), secondResult.get(15, java.util.concurrent.TimeUnit.SECONDS)));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject(
                    "SELECT count(*) FROM manual_categories WHERE owner_id = ? AND parent_id IS NOT NULL", Long.class, alice));
        } finally {
            pool.shutdownNow();
        }
    }

    private int parentStatus(UUID category, UUID parent, java.util.concurrent.CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            categories.changeParent(category, new CategoryController.ParentChange(parent), () -> alice);
            return 204;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    @Test
    void concurrentCategoryAssignmentsRespectRevision() throws Exception {
        UUID transaction = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        ledger.insert(transaction, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, ?), (?, ?, ?)",
                first, alice, "first", second, alice, "second");
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> assignFirst = () -> {
                start.await();
                try {
                    categories.assign(transaction, new CategoryController.Assignment(first, 0L), () -> alice);
                    return 204;
                } catch (org.springframework.web.server.ResponseStatusException ex) {
                    return ex.getStatusCode().value();
                }
            };
            java.util.concurrent.Callable<Integer> assignSecond = () -> {
                start.await();
                try {
                    categories.assign(transaction, new CategoryController.Assignment(second, 0L), () -> alice);
                    return 204;
                } catch (org.springframework.web.server.ResponseStatusException ex) {
                    return ex.getStatusCode().value();
                }
            };
            var one = pool.submit(assignFirst);
            var two = pool.submit(assignSecond);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(204, 409),
                    java.util.Set.of(one.get(15, java.util.concurrent.TimeUnit.SECONDS), two.get(15, java.util.concurrent.TimeUnit.SECONDS)));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject(
                    "SELECT revision FROM manual_transactions WHERE id = ?", Long.class, transaction));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void categoriesAreOwnerScopedAndAssignmentPreservesCreationRetry() throws Exception {
        String key = UUID.randomUUID().toString();
        String original = entry("EXPENSE", 1250);
        String transaction = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf())
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(transaction, "$.id");
        String created = mvc.perform(post("/api/categories").with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Alimentação\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String category = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        String assignment = "{\"categoryId\":\"" + category + "\",\"revision\":0}";
        String bobTransaction = mvc.perform(post("/api/transactions").with(user(bob)).with(csrf())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String bobId = com.jayway.jsonpath.JsonPath.read(bobTransaction, "$.id");
        mvc.perform(get("/api/categories").with(user(bob))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/categories").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Alimentação\"}")).andExpect(status().isConflict());
        mvc.perform(post("/api/categories").with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/categories/transaction/" + bobId).with(user(bob)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(assignment)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/categories/" + category).with(user(bob)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put("/api/categories/transaction/" + id).with(user(alice))
                .contentType(MediaType.APPLICATION_JSON).content(assignment)).andExpect(status().isForbidden());
        mvc.perform(put("/api/categories/transaction/" + id).with(user(bob)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(assignment)).andExpect(status().isNotFound());
        mvc.perform(put("/api/categories/transaction/" + id).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(assignment)).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/transaction/" + id).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(assignment)).andExpect(status().isConflict());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(jsonPath("$.transactions[0].categoryId").value(category));
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(delete("/api/categories/" + category).with(user(alice)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/categories/" + category).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Mercado\"}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/categories/transaction/" + id).with(user(alice)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":null,\"revision\":1}")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/categories/" + category).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void editingPreservesCreationRetryAndRejectsStaleOrOtherOwnerWrites() throws Exception {
        String key = UUID.randomUUID().toString();
        String original = entry("EXPENSE", 1250);
        String created = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf())
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        String changed = "{\"date\":\"2026-11-10\",\"description\":\"Alterado\",\"amountMinor\":2300,\"kind\":\"INCOME\",\"revision\":0}";
        String invalid = "{\"date\":\"2026-11-10\",\"description\":\"   \",\"amountMinor\":0,\"kind\":\"INCOME\",\"revision\":0}";
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/transactions/" + id).with(user(bob)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isNoContent());
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.incomeMinor").value(2300))
                .andExpect(jsonPath("$.transactions[0].revision").value(1));
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(jsonPath("$.transactions.length()").value(0));
        mvc.perform(delete("/api/transactions/" + id).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isConflict());
    }

    @Test
    void linkedEntriesCannotBeEditedAndConcurrentEditsDoNotOverwrite() throws Exception {
        UUID id = UUID.randomUUID();
        ledger.insert(id, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 10),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        UUID source = UUID.randomUUID();
        UUID capture = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, alice, source);
        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.link(alice, UUID.randomUUID(), capture, id));
        String edit = "{\"date\":\"2026-12-10\",\"description\":\"Alterado\",\"amountMinor\":200,\"kind\":\"EXPENSE\",\"revision\":0}";
        mvc.perform(put("/api/transactions/" + id).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.unlink(alice, capture));
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> task = () -> {
                start.await();
                try {
                    return ledger.update(id, alice, 0, java.time.LocalDate.of(2026, 12, 10),
                            "edited", 200, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
                } catch (org.springframework.web.server.ResponseStatusException ex) {
                    if (ex.getStatusCode().value() != 409) throw ex;
                    return false;
                }
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            start.countDown();
            org.junit.jupiter.api.Assertions.assertNotEquals(first.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(15, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject(
                    "SELECT revision FROM manual_transactions WHERE owner_id = ? AND id = ?", Long.class, alice, id));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void olderSnapshotCannotEditAManualAfterLinkCommit() {
        checkOldSnapshot(false);
    }

    @Test
    void olderSnapshotCannotLeaveAnActiveLinkOnADeletedManual() {
        checkOldSnapshot(true);
    }

    private void checkOldSnapshot(boolean deleting) {
        var date = java.time.LocalDate.of(2026, 12, 10);
        for (int isolation : java.util.List.of(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ,
                org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE)) {
            UUID manual = UUID.randomUUID(), capture = UUID.randomUUID(), source = UUID.randomUUID(), item = UUID.randomUUID();
            ledger.insert(manual, UUID.randomUUID(), alice, date, "synthetic", 100, Transaction.Kind.EXPENSE);
            jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
            jdbc.update("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES (?, ?, ?)", alice, source, item);
            jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, alice, source);
            jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader) "
                    + "VALUES (?, ?, ?, ?, 1, 'PERSONAL')", alice, capture, source, item);
            var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            snapshot.setIsolationLevel(isolation);
            var writer = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            writer.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            var refusal = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> snapshot.executeWithoutResult(status -> {
                        var pid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.activeLink(alice, capture).isEmpty());
                        writer.executeWithoutResult(other -> {
                            org.junit.jupiter.api.Assertions.assertNotEquals(pid, jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                            org.junit.jupiter.api.Assertions.assertTrue(reconciliation.link(alice, UUID.randomUUID(), capture, manual));
                        });
                        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.activeLink(alice, capture).isEmpty());
                        if (deleting) ledger.delete(manual, alice);
                        else ledger.update(manual, alice, 0, date, "synthetic edit", 200, Transaction.Kind.INCOME);
                    }));
            org.junit.jupiter.api.Assertions.assertEquals(409, refusal.getStatusCode().value());
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_transactions "
                    + "WHERE owner_id = ? AND id = ? AND revision = 0 AND amount_minor = 100 AND kind = 'EXPENSE' AND deleted_at IS NULL",
                    Integer.class, alice, manual));
            org.junit.jupiter.api.Assertions.assertEquals(manual, reconciliation.activeLink(alice, capture).orElseThrow().manualId());
            org.junit.jupiter.api.Assertions.assertFalse(ledger.delete(manual, bob));
            org.junit.jupiter.api.Assertions.assertFalse(ledger.update(manual, bob, 0, date, "synthetic edit", 300, Transaction.Kind.INCOME));
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> ledger.update(manual, alice, 0, date, "synthetic edit", 200, Transaction.Kind.INCOME));
            org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(manual, alice));
            org.junit.jupiter.api.Assertions.assertFalse(ledger.delete(manual, alice));
            org.junit.jupiter.api.Assertions.assertTrue(reconciliation.activeLink(alice, capture).isEmpty());
            org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("LINK", "UNLINK_DELETED"),
                    jdbc.queryForList("SELECT action FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ? ORDER BY revision",
                            String.class, alice, capture));
        }
    }

    @Test
    void editingWaitsForConcurrentLinkAndThenRejectsIt() throws Exception {
        UUID id = UUID.randomUUID();
        ledger.insert(id, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 10),
                "synthetic", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        UUID source = UUID.randomUUID();
        UUID capture = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, alice, source);
        var linked = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var link = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                org.junit.jupiter.api.Assertions.assertTrue(reconciliation.link(alice, UUID.randomUUID(), capture, id));
                linked.countDown();
                try {
                    if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return true;
            }));
            org.junit.jupiter.api.Assertions.assertTrue(linked.await(10, java.util.concurrent.TimeUnit.SECONDS));
            var editorStarted = new java.util.concurrent.CountDownLatch(1);
            var edit = pool.submit(() -> {
                editorStarted.countDown();
                return ledger.update(id, alice, 0, java.time.LocalDate.of(2026, 12, 10),
                        "changed", 200, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
            });
            org.junit.jupiter.api.Assertions.assertTrue(editorStarted.await(10, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> edit.get(250, java.util.concurrent.TimeUnit.MILLISECONDS));
            release.countDown();
            org.junit.jupiter.api.Assertions.assertTrue(link.get(10, java.util.concurrent.TimeUnit.SECONDS));
            var failure = org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> edit.get(10, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertInstanceOf(org.springframework.web.server.ResponseStatusException.class, failure.getCause());
            org.junit.jupiter.api.Assertions.assertEquals(100L, jdbc.queryForObject(
                    "SELECT amount_minor FROM manual_transactions WHERE owner_id = ? AND id = ?", Long.class, alice, id));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @org.junit.jupiter.api.AfterEach
    void clearBatchSecurityContext() { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("TEST_DB_URL")
                + (required("TEST_DB_URL").contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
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

    @org.junit.jupiter.api.BeforeEach
    void useUniqueSyntheticOwners() {
        org.junit.jupiter.api.Assertions.assertEquals(SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        alice = "alice-" + UUID.randomUUID();
        bob = "bob-" + UUID.randomUUID();
    }

    @Test
    void requiresAuthenticationAndCsrfForWrites() throws Exception {
        mvc.perform(get("/api/transactions").param("month", "2026-12")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/transactions").with(user(alice)).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 100))).andExpect(status().isForbidden());
    }

    @Test
    void storesAndSummarizesOnlyOwnersEntriesAndDeletesOnlyOwn() throws Exception {
        String id = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 1250)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String uuid = com.jayway.jsonpath.JsonPath.read(id, "$.id");
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("OWN_TRANSFER", 5000))).andExpect(status().isCreated());
        mvc.perform(post("/api/transactions").with(user(bob)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("INCOME", 9000))).andExpect(status().isCreated());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expensesMinor").value(1250)).andExpect(jsonPath("$.incomeMinor").value(0)).andExpect(jsonPath("$.transactions.length()").value(2)).andExpect(jsonPath("$.transactions[0].status").value("CONFIRMED"));
        mvc.perform(delete("/api/transactions/" + uuid).with(user(bob)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(delete("/api/transactions/" + uuid).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12")).andExpect(jsonPath("$.expensesMinor").value(0));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from manual_transactions where id = ? and deleted_at is not null", Integer.class, UUID.fromString(uuid)));
    }

    @Test
    void rejectsInvalidValuesAndInvalidMonth() throws Exception {
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 0))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", -1))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 100000000000L))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "not-a-month")).andExpect(status().isBadRequest());
    }

    @Test
    void retriesAreIdempotentPerOwnerAndChangedPayloadIsRejected() throws Exception {
        String key = UUID.randomUUID().toString();
        var first = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 250)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var retry = mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 250)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(first, retry);
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 251))).andExpect(status().isConflict());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "2026-12")).andExpect(jsonPath("$.expensesMinor").value(250)).andExpect(jsonPath("$.transactions.length()").value(1));
        mvc.perform(post("/api/transactions").with(user(bob)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 250))).andExpect(status().isCreated());
        String id = com.jayway.jsonpath.JsonPath.read(first, "$.id");
        mvc.perform(delete("/api/transactions/" + id).with(user(alice)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(entry("EXPENSE", 250))).andExpect(status().isConflict());
    }

    @Test
    void rejectsFractionalAmountInsteadOfRounding() throws Exception {
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-12-10\",\"description\":\"fixture\",\"amountMinor\":1.5,\"kind\":\"EXPENSE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedFinancialInputIsNotWrittenToLogs(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        String marker = "SYNTHETIC_SECRET_74291";
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-12-10\",\"description\":\"fixture\",\"amountMinor\":100,\"kind\":\"" + marker + "\"}"))
                .andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertFalse(output.getAll().contains(marker));
    }

    @Test
    void acceptsBoundaryValuesAndRejectsUnsupportedYears() throws Exception {
        String key = UUID.randomUUID().toString();
        String min = "{\"date\":\"0001-01-01\",\"description\":\"" + "x".repeat(120) + "\",\"amountMinor\":1,\"kind\":\"EXPENSE\"}";
        String max = "{\"date\":\"9998-12-31\",\"description\":\"fixture\",\"amountMinor\":99999999999,\"kind\":\"INCOME\"}";
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(min)).andExpect(status().isCreated());
        mvc.perform(post("/api/transactions").with(user(alice)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(max)).andExpect(status().isCreated());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "0001-01")).andExpect(status().isOk()).andExpect(jsonPath("$.expensesMinor").value(1));
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "9998-12")).andExpect(status().isOk()).andExpect(jsonPath("$.incomeMinor").value(99999999999L));
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "0000-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/transactions").with(user(alice)).param("month", "9999-01")).andExpect(status().isBadRequest());
    }

    @Test
    void reviewedLinkRequiresSameOwnerAndLiveEntryAndCanBeReversed() {
        UUID source = UUID.randomUUID();
        UUID capture = UUID.randomUUID();
        UUID manual = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, alice, source);
        ledger.insert(manual, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 123, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        org.junit.jupiter.api.Assertions.assertFalse(reconciliation.link(bob, UUID.randomUUID(), capture, manual));
        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.link(alice, UUID.randomUUID(), capture, manual));
        org.junit.jupiter.api.Assertions.assertFalse(reconciliation.link(alice, UUID.randomUUID(), capture, manual));
        org.junit.jupiter.api.Assertions.assertFalse(reconciliation.unlink(bob, capture));
        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.unlink(alice, capture));
        org.junit.jupiter.api.Assertions.assertTrue(reconciliation.link(alice, UUID.randomUUID(), capture, manual));
        org.junit.jupiter.api.Assertions.assertTrue(ledger.delete(manual, alice));
        org.junit.jupiter.api.Assertions.assertFalse(reconciliation.link(alice, UUID.randomUUID(), capture, manual));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL", Integer.class, alice, capture));
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NOT NULL", Integer.class, alice, capture));
    }

    @Test
    void concurrentLinkAndDeletionNeverLeaveAnActiveLinkToDeletedEntry() throws Exception {
        UUID source = UUID.randomUUID();
        UUID capture = UUID.randomUUID();
        UUID manual = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, alice, source);
        ledger.insert(manual, UUID.randomUUID(), alice, java.time.LocalDate.of(2026, 12, 1), "synthetic", 123, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var link = pool.submit(() -> { start.await(); return reconciliation.link(alice, UUID.randomUUID(), capture, manual); });
            var delete = pool.submit(() -> { start.await(); return ledger.delete(manual, alice); });
            start.countDown();
            link.get(10, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.jupiter.api.Assertions.assertTrue(delete.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL", Integer.class, alice, capture));
    }

    @Test
    void localConsentDefaultsDeniedAndOldJobsStayDeniedAfterRegrant() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        var future = java.time.Instant.now().plusSeconds(3600);
        org.junit.jupiter.api.Assertions.assertFalse(consent.activate(alice, source, 0, null));
        org.junit.jupiter.api.Assertions.assertFalse(consent.activate(alice, source, -1, future));
        org.junit.jupiter.api.Assertions.assertFalse(consent.saveCapture(alice, source, 0, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertFalse(consent.activate(bob, source, 0, future));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, future));
        org.junit.jupiter.api.Assertions.assertFalse(consent.activate(alice, source, 0, future));
        org.junit.jupiter.api.Assertions.assertFalse(consent.saveCapture(bob, source, 1, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertTrue(consent.saveCapture(alice, source, 1, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertFalse(consent.revoke(bob, source));
        org.junit.jupiter.api.Assertions.assertTrue(consent.revoke(alice, source));
        org.junit.jupiter.api.Assertions.assertFalse(consent.saveCapture(alice, source, 1, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 2, future));
        org.junit.jupiter.api.Assertions.assertFalse(consent.saveCapture(alice, source, 1, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertTrue(consent.saveCapture(alice, source, 3, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertFalse(consent.activate(alice, source, 3, java.time.Instant.now().minusSeconds(1)));
        jdbc.update("UPDATE reconciliation_sources SET local_consent_granted_at = now() - interval '2 hours', local_consent_expires_at = now() - interval '1 hour' WHERE owner_id = ? AND id = ?", alice, source);
        org.junit.jupiter.api.Assertions.assertFalse(consent.saveCapture(alice, source, 3, UUID.randomUUID()));
    }

    @Test
    void captureWaitingForCommittedRevocationIsRejected() throws Exception {
        UUID source = UUID.randomUUID();
        UUID capture = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
             var connection = java.sql.DriverManager.getConnection(required("TEST_DB_URL") + "?currentSchema=" + SCHEMA,
                required("TEST_DB_USERNAME"), required("TEST_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try (var update = connection.prepareStatement("UPDATE reconciliation_sources SET local_consent_active = false, local_consent_revision = local_consent_revision + 1 WHERE owner_id = ? AND id = ?")) {
                update.setString(1, alice);
                update.setObject(2, source);
                org.junit.jupiter.api.Assertions.assertEquals(1, update.executeUpdate());
            }
            var started = new java.util.concurrent.CountDownLatch(1);
            var pending = pool.submit(() -> { started.countDown(); return consent.saveCapture(alice, source, 1, capture); });
            org.junit.jupiter.api.Assertions.assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> pending.get(500, java.util.concurrent.TimeUnit.MILLISECONDS));
            connection.commit();
            org.junit.jupiter.api.Assertions.assertFalse(pending.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE id = ?", Integer.class, capture));
    }

    @Test
    void capturesAreIdempotentWithinSourceAndAccountAndRejectChangedPayload() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var data = new IdempotentCaptureRepository.Data("account-synthetic", "record-synthetic", -123L, "BRL", java.time.LocalDate.of(2026, 12, 1), IdempotentCaptureRepository.State.CONFIRMED);
        UUID first = UUID.randomUUID();
        var created = captures.save(alice, source, 1, first, data);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, created.outcome());
        org.junit.jupiter.api.Assertions.assertEquals(first, created.captureId());
        org.junit.jupiter.api.Assertions.assertFalse(created.toString().contains(first.toString()));
        var retry = captures.save(alice, source, 1, UUID.randomUUID(), data);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.REPEATED, retry.outcome());
        org.junit.jupiter.api.Assertions.assertEquals(first, retry.captureId());
        var changed = new IdempotentCaptureRepository.Data("account-synthetic", "record-synthetic", -124L, "BRL", java.time.LocalDate.of(2026, 12, 1), IdempotentCaptureRepository.State.CONFIRMED);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, UUID.randomUUID(), changed).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(-123L, jdbc.queryForObject("SELECT amount_minor FROM reconciliation_captures WHERE id = ?", Long.class, first));
        var changedState = new IdempotentCaptureRepository.Data("account-synthetic", "record-synthetic", -123L, "BRL", java.time.LocalDate.of(2026, 12, 1), IdempotentCaptureRepository.State.PENDING);
        var missingAmount = new IdempotentCaptureRepository.Data("account-synthetic", "record-synthetic", null, "BRL", java.time.LocalDate.of(2026, 12, 1), IdempotentCaptureRepository.State.CONFIRMED);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, UUID.randomUUID(), changedState).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, UUID.randomUUID(), missingAmount).outcome());
        UUID secondSource = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", secondSource, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, secondSource, 0, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, secondSource, 1, UUID.randomUUID(), data).outcome());
        var otherAccount = new IdempotentCaptureRepository.Data("other-synthetic", "record-synthetic", -123L, "BRL", java.time.LocalDate.of(2026, 12, 1), IdempotentCaptureRepository.State.CONFIRMED);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, first, otherAccount).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, source, 1, UUID.randomUUID(), otherAccount).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.DENIED, captures.save(bob, source, 1, UUID.randomUUID(), data).outcome());
        org.junit.jupiter.api.Assertions.assertTrue(consent.revoke(alice, source));
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.DENIED, captures.save(alice, source, 1, UUID.randomUUID(), data).outcome());
    }

    @Test
    void unidentifiedCapturesRemainDistinctAndInvalidValuesAreRejected() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var unknown = new IdempotentCaptureRepository.Data(null, null, null, null, null, IdempotentCaptureRepository.State.UNKNOWN);
        UUID firstUnknown = UUID.randomUUID();
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, source, 1, firstUnknown, unknown).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, firstUnknown, unknown).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, source, 1, UUID.randomUUID(), unknown).outcome());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new IdempotentCaptureRepository.Data("account", null, null, null, null, IdempotentCaptureRepository.State.UNKNOWN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new IdempotentCaptureRepository.Data(" ", "record", null, null, null, IdempotentCaptureRepository.State.UNKNOWN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new IdempotentCaptureRepository.Data("x".repeat(129), "record", null, null, null, IdempotentCaptureRepository.State.UNKNOWN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new IdempotentCaptureRepository.Data(null, null, 1L, null, null, IdempotentCaptureRepository.State.UNKNOWN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new IdempotentCaptureRepository.Data(null, null, 1L, "USD", null, IdempotentCaptureRepository.State.UNKNOWN));
        org.junit.jupiter.api.Assertions.assertNotNull(new IdempotentCaptureRepository.Data("x".repeat(128), "record", null, null, null, IdempotentCaptureRepository.State.UNKNOWN));
        var unknownAmount = new IdempotentCaptureRepository.Data("account", "missing-amount", null, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var zeroAmount = new IdempotentCaptureRepository.Data("account", "missing-amount", 0L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, source, 1, UUID.randomUUID(), unknownAmount).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, captures.save(alice, source, 1, UUID.randomUUID(), zeroAmount).outcome());
        org.junit.jupiter.api.Assertions.assertFalse(unknown.toString().contains("account"));
    }

    @Test
    void concurrentIdenticalCapturesCreateOnlyOneRecord() throws Exception {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var data = new IdempotentCaptureRepository.Data("account", "record", 100L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(); return captures.save(alice, source, 1, UUID.randomUUID(), data); });
            var b = pool.submit(() -> { start.await(); return captures.save(alice, source, 1, UUID.randomUUID(), data); });
            start.countDown();
            var one = a.get(10, java.util.concurrent.TimeUnit.SECONDS);
            var two = b.get(10, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(IdempotentCaptureRepository.Outcome.CREATED, IdempotentCaptureRepository.Outcome.REPEATED), java.util.Set.of(one.outcome(), two.outcome()));
            org.junit.jupiter.api.Assertions.assertEquals(one.captureId(), two.captureId());
        }
    }

    @Test
    void conflictsAreRecordedOnceAndReviewDecisionsAreOwnerScopedAndReversible() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var original = new IdempotentCaptureRepository.Data("account", "record", 100L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        var altered = new IdempotentCaptureRepository.Data("account", "record", 101L, "BRL", null, IdempotentCaptureRepository.State.CONFIRMED);
        UUID capture = UUID.randomUUID();
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CREATED, captures.save(alice, source, 1, capture, original).outcome());
        var conflict = captures.save(alice, source, 1, UUID.randomUUID(), altered);
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.CONFLICT, conflict.outcome());
        org.junit.jupiter.api.Assertions.assertNotNull(conflict.conflictId());
        var repeated = captures.save(alice, source, 1, UUID.randomUUID(), altered);
        org.junit.jupiter.api.Assertions.assertEquals(conflict.conflictId(), repeated.conflictId());
        org.junit.jupiter.api.Assertions.assertEquals(1, conflictReviews.findOpen(alice).size());
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.findOpen(bob).isEmpty());
        var item = conflictReviews.findOpen(alice).getFirst();
        org.junit.jupiter.api.Assertions.assertEquals(capture, item.captureId());
        org.junit.jupiter.api.Assertions.assertEquals(101L, item.incomingAmountMinor());
        org.junit.jupiter.api.Assertions.assertFalse(item.toString().contains("101"));
        UUID review = UUID.randomUUID();
        org.junit.jupiter.api.Assertions.assertFalse(conflictReviews.decide(bob, conflict.conflictId(), 0, ConflictReviewRepository.Action.ACKNOWLEDGE, review));
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.decide(alice, conflict.conflictId(), 0, ConflictReviewRepository.Action.ACKNOWLEDGE, review));
        org.junit.jupiter.api.Assertions.assertFalse(conflictReviews.decide(alice, conflict.conflictId(), 0, ConflictReviewRepository.Action.REOPEN, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.findOpen(alice).isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals(conflict.conflictId(), captures.save(alice, source, 1, UUID.randomUUID(), altered).conflictId());
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.findOpen(alice).isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals(conflict.conflictId(), conflictReviews.findAcknowledged(alice).getFirst().id());
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.findAcknowledged(bob).isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.decide(alice, conflict.conflictId(), 1, ConflictReviewRepository.Action.REOPEN, UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertEquals(1, conflictReviews.findOpen(alice).size());
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM reconciliation_conflict_reviews WHERE owner_id = ? AND conflict_id = ?", Integer.class, alice, conflict.conflictId()));
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(ConflictReviewRepository.Action.ACKNOWLEDGE, ConflictReviewRepository.Action.REOPEN),
                conflictReviews.history(alice, conflict.conflictId()).stream().map(ConflictReviewRepository.Review::action).toList());
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.history(bob, conflict.conflictId()).isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals(100L, jdbc.queryForObject("SELECT amount_minor FROM reconciliation_captures WHERE id = ?", Long.class, capture));
        org.junit.jupiter.api.Assertions.assertTrue(consent.revoke(alice, source));
        org.junit.jupiter.api.Assertions.assertEquals(IdempotentCaptureRepository.Outcome.DENIED, captures.save(alice, source, 1, UUID.randomUUID(), altered).outcome());
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_conflicts WHERE owner_id = ? AND capture_id = ?", Integer.class, alice, capture));
    }

    @Test
    void failedReviewEventInsertRollsBackTheStateChange() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var first = new IdempotentCaptureRepository.Data("account", "record", 1L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        var changed = new IdempotentCaptureRepository.Data("account", "record", 2L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        captures.save(alice, source, 1, UUID.randomUUID(), first);
        UUID id = captures.save(alice, source, 1, UUID.randomUUID(), changed).conflictId();
        UUID event = UUID.randomUUID();
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.decide(alice, id, 0, ConflictReviewRepository.Action.ACKNOWLEDGE, event));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> conflictReviews.decide(alice, id, 1, ConflictReviewRepository.Action.REOPEN, event));
        org.junit.jupiter.api.Assertions.assertTrue(conflictReviews.findOpen(alice).isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals(1L, jdbc.queryForObject("SELECT revision FROM reconciliation_conflicts WHERE id = ?", Long.class, id));
    }

    @Test
    void concurrentReviewsAtSameRevisionProduceOnlyOneDecision() throws Exception {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var first = new IdempotentCaptureRepository.Data("account", "record", 1L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        var changed = new IdempotentCaptureRepository.Data("account", "record", 2L, "BRL", null, IdempotentCaptureRepository.State.PENDING);
        captures.save(alice, source, 1, UUID.randomUUID(), first);
        UUID id = captures.save(alice, source, 1, UUID.randomUUID(), changed).conflictId();
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(); return conflictReviews.decide(alice, id, 0, ConflictReviewRepository.Action.ACKNOWLEDGE, UUID.randomUUID()); });
            var b = pool.submit(() -> { start.await(); return conflictReviews.decide(alice, id, 0, ConflictReviewRepository.Action.ACKNOWLEDGE, UUID.randomUUID()); });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertNotEquals(a.get(10, java.util.concurrent.TimeUnit.SECONDS), b.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_conflict_reviews WHERE owner_id = ? AND conflict_id = ?", Integer.class, alice, id));
    }

    @Test
    void encryptedCredentialsAreOwnerScopedRotatableAndDisabledAfterRevocation() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        byte[] firstBytes = new byte[32]; firstBytes[0] = 11;
        byte[] secondBytes = new byte[32]; secondBytes[0] = 22;
        var firstKey = new javax.crypto.spec.SecretKeySpec(firstBytes, "AES");
        var secondKey = new javax.crypto.spec.SecretKeySpec(secondBytes, "AES");
        byte[] secret = "synthetic-provider-credential".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.create(null, source, 0, 1, firstKey, secret));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, source, -1, 1, firstKey).isEmpty());
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.rotate(alice, source, 0, 1, 1, null, 2, secondKey));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.disable(null, source, 1));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.create(alice, source, 0, 1, firstKey, secret));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.create(bob, source, 1, 1, firstKey, secret));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.create(alice, source, 1, 1, firstKey, secret));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.create(alice, source, 1, 1, firstKey, secret));
        byte[] envelope = jdbc.queryForObject("SELECT envelope FROM credential_envelopes WHERE owner_id = ? AND source_id = ?", byte[].class, alice, source);
        org.junit.jupiter.api.Assertions.assertFalse(new String(envelope, java.nio.charset.StandardCharsets.ISO_8859_1).contains("synthetic-provider-credential"));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(bob, source, 1, 1, firstKey).isEmpty());
        UUID otherSource = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", otherSource, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, otherSource, 0, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, otherSource, 1, 1, firstKey).isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) "
                        + "SELECT owner_id, ?, key_version, revision, envelope FROM credential_envelopes WHERE owner_id = ? AND source_id = ?",
                        otherSource, alice, source));
        org.junit.jupiter.api.Assertions.assertArrayEquals(secret, credentialVault.load(alice, source, 1, 1, firstKey).orElseThrow());
        org.junit.jupiter.api.Assertions.assertThrows(br.com.acompanhamento.integration.credentials.CredentialCipher.CredentialException.class,
                () -> credentialVault.load(alice, source, 1, 1, secondKey));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.rotate(alice, source, 1, 0, 1, firstKey, 2, secondKey));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.rotate(alice, source, 1, 1, 1, firstKey, 2, firstKey));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.rotate(alice, source, 1, 1, 1, firstKey, 2, secondKey));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, source, 1, 1, firstKey).isEmpty());
        org.junit.jupiter.api.Assertions.assertArrayEquals(secret, credentialVault.load(alice, source, 1, 2, secondKey).orElseThrow());
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM credential_nonce_registry WHERE owner_id = ? AND source_id = ?", Integer.class, alice, source));
        org.junit.jupiter.api.Assertions.assertTrue(consent.revoke(alice, source));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, source, 1, 2, secondKey).isEmpty());
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.disable(bob, source, 2));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.disable(alice, source, 2));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.disable(alice, source, 2));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 2, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, source, 3, 2, secondKey).isEmpty());
        byte[] thirdBytes = new byte[32]; thirdBytes[0] = 33;
        var thirdKey = new javax.crypto.spec.SecretKeySpec(thirdBytes, "AES");
        byte[] replacement = "synthetic-replacement".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.replaceDisabled(alice, source, 1, 3, 3, thirdKey, replacement));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.replaceDisabled(alice, source, 3, 2, 3, thirdKey, replacement));
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.replaceDisabled(alice, source, 3, 3, 2, thirdKey, replacement));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.replaceDisabled(alice, source, 3, 3, 3, thirdKey, replacement));
        org.junit.jupiter.api.Assertions.assertArrayEquals(replacement, credentialVault.load(alice, source, 3, 3, thirdKey).orElseThrow());
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.replaceDisabled(alice, source, 3, 4, 4, thirdKey, replacement));
    }

    @Test
    void competingCredentialRotationsCannotBothWin() throws Exception {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        byte[] a = new byte[32]; a[0] = 31;
        byte[] b = new byte[32]; b[0] = 32;
        var keyA = new javax.crypto.spec.SecretKeySpec(a, "AES");
        var keyB = new javax.crypto.spec.SecretKeySpec(b, "AES");
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.create(alice, source, 1, 1, keyA, new byte[]{42}));
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> { start.await(); return credentialVault.rotate(alice, source, 1, 1, 1, keyA, 2, keyB); });
            var two = pool.submit(() -> { start.await(); return credentialVault.rotate(alice, source, 1, 1, 1, keyA, 2, keyB); });
            start.countDown();
            org.junit.jupiter.api.Assertions.assertNotEquals(one.get(10, java.util.concurrent.TimeUnit.SECONDS), two.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[]{42}, credentialVault.load(alice, source, 1, 2, keyB).orElseThrow());
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.disable(alice, source, 2));
        byte[] c = new byte[32]; c[0] = 33;
        var keyC = new javax.crypto.spec.SecretKeySpec(c, "AES");
        org.junit.jupiter.api.Assertions.assertFalse(credentialVault.replaceDisabled(alice, source, 1, 3, 3, keyC, new byte[]{43}));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 1, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.replaceDisabled(alice, source, 2, 3, 3, keyC, new byte[]{43}));
    }

    @Test
    void corruptedEnvelopeAndWrongRotationKeyFailWithoutReplacingCredential(org.springframework.boot.test.system.CapturedOutput output) {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        byte[] keyBytes = new byte[32]; keyBytes[0] = 44;
        byte[] wrongBytes = new byte[32]; wrongBytes[0] = 45;
        var key = new javax.crypto.spec.SecretKeySpec(keyBytes, "AES");
        var wrong = new javax.crypto.spec.SecretKeySpec(wrongBytes, "AES");
        byte[] secret = "SYNTHETIC_VAULT_MARKER_5832".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.create(alice, source, 1, 1, key, secret));
        org.junit.jupiter.api.Assertions.assertThrows(br.com.acompanhamento.integration.credentials.CredentialCipher.CredentialException.class,
                () -> credentialVault.rotate(alice, source, 1, 1, 1, wrong, 2, key));
        org.junit.jupiter.api.Assertions.assertArrayEquals(secret, credentialVault.load(alice, source, 1, 1, key).orElseThrow());
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM credential_nonce_registry WHERE owner_id = ? AND source_id = ?", Integer.class, alice, source));
        jdbc.update("UPDATE credential_envelopes SET envelope = set_byte(envelope, octet_length(envelope) - 1, get_byte(envelope, octet_length(envelope) - 1) # 1) WHERE owner_id = ? AND source_id = ?", alice, source);
        org.junit.jupiter.api.Assertions.assertThrows(br.com.acompanhamento.integration.credentials.CredentialCipher.CredentialException.class,
                () -> credentialVault.load(alice, source, 1, 1, key));
        org.junit.jupiter.api.Assertions.assertFalse(output.getAll().contains("SYNTHETIC_VAULT_MARKER_5832"));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.disable(alice, source, 1));
    }

    @Test
    void credentialReadWaitingForCommittedRevocationIsDenied() throws Exception {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        var key = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.create(alice, source, 1, 1, key, new byte[]{42}));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
             var connection = java.sql.DriverManager.getConnection(required("TEST_DB_URL") + "?currentSchema=" + SCHEMA,
                required("TEST_DB_USERNAME"), required("TEST_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try (var update = connection.prepareStatement("UPDATE reconciliation_sources SET local_consent_active = false, local_consent_revision = local_consent_revision + 1 WHERE owner_id = ? AND id = ?")) {
                update.setString(1, alice);
                update.setObject(2, source);
                org.junit.jupiter.api.Assertions.assertEquals(1, update.executeUpdate());
            }
            var started = new java.util.concurrent.CountDownLatch(1);
            var pending = pool.submit(() -> { started.countDown(); return credentialVault.load(alice, source, 1, 1, key); });
            org.junit.jupiter.api.Assertions.assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> pending.get(500, java.util.concurrent.TimeUnit.MILLISECONDS));
            connection.commit();
            org.junit.jupiter.api.Assertions.assertTrue(pending.get(10, java.util.concurrent.TimeUnit.SECONDS).isEmpty());
        }
    }

    @Test
    void credentialDisableWaitsForSourceLock() throws Exception {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        var key = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.create(alice, source, 1, 1, key, new byte[]{42}));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
             var connection = java.sql.DriverManager.getConnection(required("TEST_DB_URL") + "?currentSchema=" + SCHEMA,
                required("TEST_DB_USERNAME"), required("TEST_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE")) {
                lock.setString(1, alice);
                lock.setObject(2, source);
                try (var result = lock.executeQuery()) { org.junit.jupiter.api.Assertions.assertTrue(result.next()); }
            }
            var started = new java.util.concurrent.CountDownLatch(1);
            var pending = pool.submit(() -> { started.countDown(); return credentialVault.disable(alice, source, 1); });
            org.junit.jupiter.api.Assertions.assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> pending.get(500, java.util.concurrent.TimeUnit.MILLISECONDS));
            connection.commit();
            org.junit.jupiter.api.Assertions.assertTrue(pending.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertTrue(credentialVault.load(alice, source, 1, 1, key).isEmpty());
    }

    @Test
    void syntheticBatchReportsUnknownEmptyAndRetainsConflictsForReview() {
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        var first = new IdempotentCaptureRepository.Data("account", "one", -100L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var second = new IdempotentCaptureRepository.Data("account", "two", null, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 0, java.util.List.of()));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(alice, null, java.util.List.of()));
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 0, java.util.List.of()));
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 1, java.util.List.of(first)));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(alice, null, java.util.List.of()));
        org.junit.jupiter.api.Assertions.assertEquals(SyntheticBatchService.Status.EMPTY_UNCONFIRMED, batches.ingest(alice, source, 1, java.util.List.of()).status());
        var stored = batches.ingest(alice, source, 1, java.util.List.of(first, second));
        org.junit.jupiter.api.Assertions.assertEquals(SyntheticBatchService.Status.STORED_UNVERIFIED, stored.status());
        org.junit.jupiter.api.Assertions.assertEquals(2, stored.created());
        var repeat = batches.ingest(alice, source, 1, java.util.List.of(first, second));
        org.junit.jupiter.api.Assertions.assertEquals(2, repeat.repeated());
        var noId = new IdempotentCaptureRepository.Data(null, null, null, null, null, IdempotentCaptureRepository.State.UNKNOWN);
        var unidentified = batches.ingest(alice, source, 1, java.util.List.of(noId));
        org.junit.jupiter.api.Assertions.assertEquals(1, unidentified.unidentified());
        org.junit.jupiter.api.Assertions.assertEquals(1, batches.ingest(alice, source, 1, java.util.List.of(noId)).created());
        var changed = new IdempotentCaptureRepository.Data("account", "two", 0L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var review = batches.ingest(alice, source, 1, java.util.List.of(first, changed));
        org.junit.jupiter.api.Assertions.assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, review.status());
        org.junit.jupiter.api.Assertions.assertEquals(1, review.conflicts());
        org.junit.jupiter.api.Assertions.assertEquals(1, conflictReviews.findOpen(alice).size());
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 1, java.util.Collections.nCopies(1001, first)));
        java.util.List<IdempotentCaptureRepository.Data> inconsistent = new java.util.AbstractList<>() {
            @Override public int size() { return 1; }
            @Override public IdempotentCaptureRepository.Data get(int index) { return first; }
            @Override public java.util.Iterator<IdempotentCaptureRepository.Data> iterator() {
                return java.util.Collections.nCopies(1001, first).iterator();
            }
        };
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 1, inconsistent));
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(bob, source, 1, java.util.List.of(first)));
        org.junit.jupiter.api.Assertions.assertTrue(consent.revoke(alice, source));
        org.junit.jupiter.api.Assertions.assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(alice, source, 1, java.util.List.of(first)));
    }

    @Test
    void syntheticBatchRollsBackEveryCaptureWhenLaterInsertFails() {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(alice, null, java.util.List.of()));
        UUID source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, alice);
        org.junit.jupiter.api.Assertions.assertTrue(consent.activate(alice, source, 0, java.time.Instant.now().plusSeconds(3600)));
        var first = new IdempotentCaptureRepository.Data("account", "synthetic-ok", 1L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var fail = new IdempotentCaptureRepository.Data("account", "synthetic-fail", 2L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        jdbc.execute("CREATE FUNCTION synthetic_batch_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.external_record_key = 'synthetic-fail' THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER synthetic_batch_failure BEFORE INSERT ON reconciliation_captures FOR EACH ROW EXECUTE FUNCTION synthetic_batch_failure()");
        try {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> batches.ingest(alice, source, 1, java.util.List.of(first, fail)));
            org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, alice, source));
            batches.ingest(alice, source, 1, java.util.List.of(first));
            var changed = new IdempotentCaptureRepository.Data("account", "synthetic-ok", 99L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class, () -> batches.ingest(alice, source, 1, java.util.List.of(changed, fail)));
            org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, alice, source));
            org.junit.jupiter.api.Assertions.assertEquals(0, conflictReviews.findOpen(alice).size());
        } finally {
            jdbc.execute("DROP TRIGGER synthetic_batch_failure ON reconciliation_captures");
            jdbc.execute("DROP FUNCTION synthetic_batch_failure()");
        }
    }

    private static List<ManualCsv.Row> cardRows(String... ids) {
        var csv = new StringBuilder("id,date,description,amount_minor,kind");
        for (String id : ids) csv.append('\n').append(id).append(",2026-06-12,Synthetic purchase,1234,CARD_PURCHASE");
        return ManualCsv.parse(csv.toString());
    }

    private void assertCardConflict(String owner, List<ManualCsv.Row> rows) {
        for (var item : manualCsvService.preview(owner, rows)) {
            assertEquals("CONFLICT", item.state());
            assertEquals(null, item.matchesCurrent());
            assertEquals(false, item.possibleDuplicate());
        }
        var conflict = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> manualCsvService.apply(owner, UUID.randomUUID(), "synthetic-conflict", rows));
        assertEquals(409, conflict.getStatusCode().value());
    }

    @Test
    void cardIssuersRemainDistinctButUnqualifiedHistoryRequiresReviewInEitherDirection() {
        String original = "ofx_card_" + "a".repeat(32);
        String first = original + "_" + "b".repeat(32), second = original + "_" + "c".repeat(32);
        manualCsvService.apply(alice, UUID.randomUUID(), "synthetic-old", cardRows(original));
        assertEquals("REPEATED", manualCsvService.preview(alice, cardRows(original)).getFirst().state());
        assertCardConflict(alice, cardRows(first));
        assertCardConflict(alice, cardRows(second));
        assertEquals("NEW", manualCsvService.preview(bob, cardRows(first)).getFirst().state());
        manualCsvService.apply(bob, UUID.randomUUID(), "synthetic-first", cardRows(first));
        var other = manualCsvService.preview(bob, cardRows(second)).getFirst();
        assertEquals("NEW", other.state());
        assertEquals(true, other.possibleDuplicate());
        manualCsvService.apply(bob, UUID.randomUUID(), "synthetic-second", cardRows(second));
        var both = cardRows(first, second);
        assertEquals(List.of("REPEATED", "REPEATED"), manualCsvService.preview(bob, both).stream()
                .map(ManualCsvService.Preview::state).toList());
        manualCsvService.apply(bob, UUID.randomUUID(), "synthetic-redelivery", both);
        assertCardConflict(bob, cardRows(original));
        var different = List.of(new ManualCsv.Row(first, LocalDate.of(2026, 6, 13), "Changed", 2345, Transaction.Kind.CARD_PURCHASE));
        assertCardConflict(bob, different);
        assertCardConflict(alice, different);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Integer.class, alice));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Integer.class, bob));
    }

    @Test
    void mixedCardGenerationsRollbackWithoutReservingArbitraryManualIds() {
        String original = "ofx_card_" + "d".repeat(32);
        String current = original + "_" + "e".repeat(32);
        assertCardConflict(alice, cardRows(original, current));
        assertCardConflict(alice, cardRows(current, original));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, alice));
        var manual = cardRows(original + "_note", original + "_" + "g".repeat(32), original + "x" + "b".repeat(32),
                original + "_" + "A".repeat(32), original + "_" + "1".repeat(31), original.replace('_', 'x'), current + "1");
        manualCsvService.apply(alice, UUID.randomUUID(), "synthetic-manual", manual);
        assertEquals("NEW", manualCsvService.preview(alice, cardRows(original)).getFirst().state());
        assertEquals("NEW", manualCsvService.preview(alice, cardRows(current)).getFirst().state());
        manualCsvService.apply(alice, UUID.randomUUID(), "synthetic-qualified", cardRows(current));
        jdbc.update("UPDATE manual_transactions SET deleted_at = now() WHERE owner_id = ?", alice);
        assertCardConflict(alice, cardRows(current));
        assertCardConflict(alice, cardRows(original));
    }

    @Test
    void simultaneousLegacyAndQualifiedCardImportsCannotBothCommit() throws Exception {
        String original = "ofx_card_" + "f".repeat(32);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var attempts = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for (String key : List.of(original, original + "_" + "a".repeat(32))) {
                attempts.add(workers.submit(() -> {
                    start.await();
                    try {
                        manualCsvService.apply(alice, UUID.randomUUID(), "synthetic-race", cardRows(key));
                        return 204;
                    } catch (org.springframework.web.server.ResponseStatusException error) {
                        return error.getStatusCode().value();
                    }
                }));
            }
            start.countDown();
            var statuses = new java.util.ArrayList<Integer>();
            for (var attempt : attempts) statuses.add(attempt.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(List.of(204, 409), statuses.stream().sorted().toList());
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, alice));
    }

    @Test
    void csvApplicationRoundTripsDoNotScaleWithTheNumberOfRows() throws Exception {
        int[] single = measureCsvApplication(1);
        int[] full = measureCsvApplication(200);
        org.junit.jupiter.api.Assertions.assertTrue(single[0] <= 10 && single[1] <= 7);
        assertEquals(single[0], full[0]);
        assertEquals(single[1], full[1]);
    }

    private int[] measureCsvApplication(int size) throws Exception {
        var rows = java.util.stream.IntStream.range(0, size).mapToObj(i -> new ManualCsv.Row(
                "bulk_" + i, java.time.LocalDate.of(2026, 1, 1), "Synthetic " + i, 100L + i,
                Transaction.Kind.EXPENSE)).toList();
        var statements = new java.util.concurrent.atomic.AtomicInteger();
        try (var database = jdbc.getDataSource().getConnection()) {
            database.setAutoCommit(false);
            try {
                var counted = countingJdbc(database, statements);
                var service = new ManualCsvService(counted, new LedgerRepository(counted));
                var initial = UUID.randomUUID();
                var replay = UUID.randomUUID();
                service.apply(alice, initial, "synthetic", rows);
                int fresh = statements.getAndSet(0);
                service.apply(alice, replay, "synthetic", rows);
                int repeated = statements.get();
                assertEquals(size, counted.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, alice));
                assertEquals(size, counted.queryForObject("SELECT count(*) FROM manual_csv_rows WHERE owner_id = ?", Integer.class, alice));
                assertEquals(2, counted.queryForObject("""
                        SELECT count(*) FROM ledger_operations o
                        JOIN manual_csv_rows c ON c.owner_id = o.owner_id AND c.transaction_id = o.transaction_id
                        WHERE o.owner_id = ? AND o.id IN (?, ?) AND c.external_id = 'bulk_0' AND o.status = 'APPLIED'
                        """, Integer.class, alice, initial, replay));
                return new int[]{fresh, repeated};
            } finally {
                database.rollback();
            }
        }
    }

    private static String entry(String kind, long amount) {
        return "{\"date\":\"2026-12-10\",\"description\":\"Compra de teste\",\"amountMinor\":" + amount + ",\"kind\":\"" + kind + "\"}";
    }
}
