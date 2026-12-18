package com.salarybook

import com.salarybook.data.local.PersonalFixedItemCodec
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalFixedItemCodecTest {

    @Test
    fun decode_mergesDuplicateNamesKeepingOrder() {
        val items = PersonalFixedItemCodec.decode("餐补|10.1\n交通补|20\n餐补|0.2")
        assertEquals(2, items.size)
        assertEquals("餐补", items[0].name)
        assertEquals(10.3, items[0].amount, 0.0001)
        assertEquals("交通补", items[1].name)
        assertEquals(20.0, items[1].amount, 0.0001)
    }
}