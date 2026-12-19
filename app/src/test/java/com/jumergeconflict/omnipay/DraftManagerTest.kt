package com.jumergeconflict.omnipay

import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.Ledger
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.security.Recipient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftManagerTest {
    private class FakeLedger(var money: Long = 12_450_75) : Ledger {
        val executed = mutableListOf<Draft>()
        override suspend fun balance() = money
        override suspend fun execute(draft: Draft): PayResult {
            if (draft.amount > money) return PayResult.Failed(Errors.INSUFFICIENT_BALANCE)
            money -= draft.amount
            executed += draft
            return PayResult.Success(Txn("TXN1", TxnType.SENT, draft.nameBn, draft.nameEn, draft.phone, draft.amount, 0), money)
        }
    }

    private val ledger = FakeLedger()
    private val bio = FakeBiometrics()
    private val shield = FakeShield()
    private var now = 0L
    private val drafts = DraftManager(ledger, bio, shield) { now }

    private suspend fun create(amount: Long, kind: DraftKind = DraftKind.SEND) = drafts.create(kind, "রহিম", "Rahim", "01710000101", amount)
    private suspend fun draft(amount: Long = 500_00) = (create(amount) as DraftResult.Ok).draft
    private fun DraftResult.code() = (this as DraftResult.Rejected).error.code
    private fun PayResult.code() = (this as PayResult.Failed).error.code

    @Test fun `each person in a group is held to one payment's limit`() = runTest {
        ledger.money = 100_000_00
        val r = drafts.createGroup(listOf(Recipient("রহিম", "Rahim", "01710000101", 26_000_00), Recipient("করিম", "Karim", "01710000102", 100_00)))
        assertEquals("LIMIT_EXCEEDED", r.code())
        assertTrue((r as DraftResult.Rejected).error.en.startsWith("Rahim: "))
    }

    @Test fun `a loan can be paid off whole, over one payment's limit`() = runTest {
        ledger.money = 100_000_00
        assertTrue(create(25_187_50, DraftKind.LOAN_REPAY) is DraftResult.Ok)
        assertEquals("LIMIT_EXCEEDED", create(25_187_50).code())
    }

    @Test fun `a draft alone moves nothing`() = runTest {
        draft()
        assertEquals(12_450_75, ledger.money)
        assertEquals(0, bio.calls)
    }

    @Test fun `yes plus biometrics pays exactly once`() = runTest {
        val d = draft()
        val paid = drafts.confirm(d.id, userSaidYes = true) as PayResult.Success
        assertEquals(11_950_75, paid.newBalance)
        assertEquals("DRAFT_NOT_FOUND", drafts.confirm(d.id, userSaidYes = true).code())
        assertEquals(1, ledger.executed.size)
        assertEquals("the owner approves this payment and no other", "a1", bio.approved)
    }

    @Test fun `nothing can be paid when the fraud check didn't work`() = runTest {
        shield.risk = null
        assertEquals("NOT_CHECKED", create(500_00).code())
    }

    @Test fun `two confirmations at once still pay once`() = runTest {
        val d = draft()
        val results = List(2) { async { drafts.confirm(d.id, userSaidYes = true) } }.awaitAll()
        assertEquals(1, results.count { it is PayResult.Success })
        assertEquals(1, ledger.executed.size)
    }

    @Test fun `without a yes the biometric prompt never appears`() = runTest {
        assertEquals("CONFIRMATION_REQUIRED", drafts.confirm(draft().id, userSaidYes = false).code())
        assertEquals(0, bio.calls)
        assertTrue(ledger.executed.isEmpty())
    }

    @Test fun `failed biometrics move nothing and keep the draft`() = runTest {
        val d = draft()
        bio.result = BiometricResult.Cancelled
        assertEquals("BIOMETRIC_CANCELLED", drafts.confirm(d.id, userSaidYes = true).code())
        assertEquals(12_450_75, ledger.money)
        assertEquals(d, drafts.get(d.id))
    }

    @Test fun `drafts expire after two minutes`() = runTest {
        val d = draft()
        now = DraftManager.TTL_MS + 1
        assertEquals("DRAFT_EXPIRED", drafts.confirm(d.id, userSaidYes = true).code())
        assertNull(drafts.get(d.id))
        assertEquals(0, bio.calls)
    }

    @Test fun `a draft that expires behind the biometric prompt does not pay`() = runTest {
        val d = draft()
        bio.onAuthenticate = { now = DraftManager.TTL_MS + 1 }
        assertEquals("DRAFT_EXPIRED", drafts.confirm(d.id, userSaidYes = true).code())
        assertTrue(ledger.executed.isEmpty())
    }

    @Test fun `a draft cancelled behind the biometric prompt does not pay`() = runTest {
        val d = draft()
        bio.onAuthenticate = { drafts.cancel(d.id) }
        assertEquals("DRAFT_NOT_FOUND", drafts.confirm(d.id, userSaidYes = true).code())
        assertTrue(ledger.executed.isEmpty())
    }

    @Test fun `limits are enforced`() = runTest {
        assertEquals("INVALID_AMOUNT", create(0).code())
        assertEquals("INVALID_AMOUNT", create(-100).code())
        assertEquals("INSUFFICIENT_BALANCE", create(12_450_76).code())
        ledger.money = 100_000_00
        assertEquals("LIMIT_EXCEEDED", create(25_000_01).code())
        assertTrue(create(25_000_00) is DraftResult.Ok)
        assertEquals("RECHARGE_LIMIT", create(19_99, DraftKind.RECHARGE).code())
        assertEquals("RECHARGE_LIMIT", create(1_000_01, DraftKind.RECHARGE).code())
        assertTrue(create(20_00, DraftKind.RECHARGE) is DraftResult.Ok)
    }

    @Test fun `balance is checked again at confirmation`() = runTest {
        val d = draft(10_000_00)
        ledger.money = 1_00
        assertEquals("INSUFFICIENT_BALANCE", drafts.confirm(d.id, userSaidYes = true).code())
        assertTrue(ledger.executed.isEmpty())
    }
}
