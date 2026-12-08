package com.example

import com.example.ui.screens.DocTimeBucket
import com.example.ui.screens.classifyDocTimeBucket
import com.example.ui.screens.isNumericOrFinancialCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class DocumentsAndPreviewHelperTest {

    private fun makeTime(year: Int, monthZeroBased: Int, day: Int, hour: Int = 14): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun classifyDocTimeBucket_groupsTodayYesterdayWeekMonthOlder() {
        // Friday, Dec 11, 2026 -> works cleanly for both Sunday-start and Monday-start weeks.
        val now = makeTime(2026, Calendar.DECEMBER, 11, 15)

        assertEquals(DocTimeBucket.TODAY, classifyDocTimeBucket(makeTime(2026, Calendar.DECEMBER, 11, 9), now))
        assertEquals(DocTimeBucket.YESTERDAY, classifyDocTimeBucket(makeTime(2026, Calendar.DECEMBER, 10, 18), now))
        assertEquals(DocTimeBucket.THIS_WEEK, classifyDocTimeBucket(makeTime(2026, Calendar.DECEMBER, 8, 12), now))
        assertEquals(DocTimeBucket.THIS_MONTH, classifyDocTimeBucket(makeTime(2026, Calendar.DECEMBER, 2, 12), now))
        assertEquals(DocTimeBucket.OLDER, classifyDocTimeBucket(makeTime(2026, Calendar.NOVEMBER, 25, 12), now))
        assertEquals(DocTimeBucket.OLDER, classifyDocTimeBucket(0L, now))
    }

    @Test
    fun isNumericOrFinancialCell_detectsNumbersCurrencyPercentDates() {
        assertTrue(isNumericOrFinancialCell("42"))
        assertTrue(isNumericOrFinancialCell("-1,250.50"))
        assertTrue(isNumericOrFinancialCell("18.5%"))
        assertTrue(isNumericOrFinancialCell("$1,999.00"))
        assertTrue(isNumericOrFinancialCell("500.000 VND"))
        assertTrue(isNumericOrFinancialCell("2026-12-08"))
        assertTrue(isNumericOrFinancialCell("15/08/2026"))

        assertFalse(isNumericOrFinancialCell(""))
        assertFalse(isNumericOrFinancialCell("Doanh thu Q1"))
        assertFalse(isNumericOrFinancialCell("Nguyen Thanh An"))
    }
}
