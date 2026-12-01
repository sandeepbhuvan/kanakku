package dev.sandeep.kanakku

import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.sms.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Sample texts follow the common shapes of Indian bank SMS; numbers and names are made up. */
class SmsParserTest {

    @Test fun hdfcUpiMultiline() {
        val p = SmsParser.parse("Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 01/12/26\nRef 433512345678\nNot You?\nCall 18002586161")
        assertTrue(p.ok)
        assertEquals(TxType.DEBIT, p.type)
        assertEquals(25000L, p.amountPaise)
        assertEquals("1234", p.last4)
        assertEquals("Swiggy", p.payee)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
        assertEquals("HDFC Bank", p.bank)
        assertEquals("433512345678", p.ref)
    }

    @Test fun hdfcCard() {
        val p = SmsParser.parse("Spent Rs.1,299.00 On HDFC Bank Card 5678 At AMAZON PAY On 2026-12-01:14:22:10.Not You? To Block+Reissue Call 18002586161")
        assertEquals(129900L, p.amountPaise)
        assertEquals("5678", p.last4)
        assertEquals("Amazon Pay", p.payee)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
        assertEquals(LocalTime.of(14, 22), p.time)
    }

    @Test fun sbiUpi() {
        val p = SmsParser.parse("Dear UPI user A/C X1234 debited by 250.0 on date 01Dec26 trf to SWIGGY Refno 433512345678. If not u? call 1800111109. -SBI")
        assertTrue(p.ok)
        assertEquals(25000L, p.amountPaise)
        assertEquals("1234", p.last4)
        assertEquals("Swiggy", p.payee)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
        assertEquals("State Bank of India", p.bank)
    }

    @Test fun sbiCredit() {
        val p = SmsParser.parse("Dear SBI User, your A/c X1234-credited by Rs.50000 on 01Dec26 transfer from ACME CORP Ref No 412345678901 -SBI")
        assertEquals(TxType.CREDIT, p.type)
        assertEquals(5000000L, p.amountPaise)
        assertEquals("Acme Corp", p.payee)
    }

    @Test fun iciciDebitWithMerchantCredited() {
        val p = SmsParser.parse("ICICI Bank Acct XX123 debited for Rs 450.00 on 01-Dec-26; ZOMATO credited. UPI:433512345678. Call 18002662 for dispute.")
        assertEquals(TxType.DEBIT, p.type)
        assertEquals(45000L, p.amountPaise)
        assertEquals("Zomato", p.payee)
        assertEquals("123", p.last4)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
    }

    @Test fun axisUpi() {
        val p = SmsParser.parse("INR 1,200.00 debited\nA/c no. XX1234\n01-12-26, 18:22:11\nUPI/P2M/433512345678/RELIANCE RETAIL\nNot you? SMS BLOCKUPI Cust ID to 919951860002\nAxis Bank")
        assertEquals(120000L, p.amountPaise)
        assertEquals("Reliance Retail", p.payee)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
        assertEquals(LocalTime.of(18, 22), p.time)
        assertEquals("Axis Bank", p.bank)
    }

    @Test fun federalVpa() {
        val p = SmsParser.parse("Rs 300.00 debited from your A/c XX1234 to VPA swiggy@icici on 01-12-2026 15:20:11. Ref No 433512345678 - Federal Bank")
        assertEquals(30000L, p.amountPaise)
        assertEquals("swiggy@icici", p.payee)
        assertEquals("Federal Bank", p.bank)
        assertEquals(LocalTime.of(15, 20), p.time)
    }

    @Test fun southIndianBank() {
        val p = SmsParser.parse("INR 500.00 debited from A/c X1234 on 01-Dec-26 for UPI-433512345678-RAHUL K. Avl Bal INR 2000.00 -South Indian Bank")
        assertEquals(50000L, p.amountPaise)
        assertEquals("Rahul K", p.payee)
        assertEquals("South Indian Bank", p.bank)
    }

    @Test fun keralaBank() {
        val p = SmsParser.parse("Your A/c XXXX4321 is debited with Rs.200.00 on 30-11-2026 towards UPI. Avl Bal Rs.1500.00 - Kerala Bank")
        assertEquals(20000L, p.amountPaise)
        assertEquals("4321", p.last4)
        assertEquals(LocalDate.of(2026, 11, 30), p.date)
        assertEquals("Kerala Bank (Kerala State Co-operative Bank)", p.bank)
    }

    @Test fun creditCardSpend() {
        val p = SmsParser.parse("Rs.2,500.00 spent on your SBI Credit Card ending 4321 at FLIPKART on 01/12/26. Trxn. not done by you? Report at https://sbicard.com")
        assertEquals(250000L, p.amountPaise)
        assertEquals("4321", p.last4)
        assertEquals("Flipkart", p.payee)
    }

    @Test fun salaryCredit() {
        val p = SmsParser.parse("Rs.45000.00 credited to your A/c XX1234 on 01-12-26 by NEFT from ACME TECH. Avl Bal Rs.52000.00")
        assertEquals(TxType.CREDIT, p.type)
        assertEquals("Acme Tech", p.payee)
    }

    @Test fun skipsOtpPromoAndDue() {
        assertTrue(SmsParser.parse("123456 is your OTP for txn of Rs 500 at AMAZON. Do not share.").skipped)
        assertTrue(SmsParser.parse("Your credit card bill of Rs 4,500 is due on 05-12-26").skipped)
        assertFalse(SmsParser.parse("Get a pre-approved loan up to Rs 5,00,000 today!").ok)
        assertTrue(SmsParser.parse("Rahul has requested money Rs 100 via UPI").skipped)
    }

    @Test fun splitsBlankLineSeparated() {
        val blob = "Sent Rs.250.00\nTo SWIGGY\nOn 01/12/26\n\nSpent Rs.100 at UBER on 01/12/26"
        assertEquals(2, SmsParser.split(blob).size)
    }

    @Test fun splitsOnePerLine() {
        val blob = "Rs 300.00 debited from A/c XX1234 to VPA a@ybl on 01-12-2026\nRs 120.00 debited from A/c XX1234 to VPA b@ybl on 01-12-2026"
        assertEquals(2, SmsParser.split(blob).size)
    }

    @Test fun sameRefSameKey() {
        val a = SmsParser.parse("Sent Rs.250.00\nTo SWIGGY\nOn 01/12/26\nRef 433512345678")
        val b = SmsParser.parse("Sent Rs.250.00\nTo SWIGGY\nOn 01/12/26\nRef 433512345678")
        assertEquals(a.dedupeKey(), b.dedupeKey())
    }
}
