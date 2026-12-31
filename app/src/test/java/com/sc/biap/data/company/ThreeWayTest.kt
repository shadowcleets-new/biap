/**
 * @file ThreeWayTest.kt
 * @description How one record is reconciled between this phone and the company: counters add up
 *   once, whoever changed them, and also when a send is delivered after the app was restarted.
 */
package com.sc.biap.data.company

import com.sc.biap.data.company.ThreeWay.Decision
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThreeWayTest {
    private fun o(s: String) = Json.parseToJsonElement(s).jsonObject
    private val counters = setOf("stock.*", "remaining")

    @Test fun agreeingCopiesNeedNothing() {
        val d = o("""{"name":"A","updatedAt":1}""")
        assertEquals(Decision.Agreed, ThreeWay.decide(d, d, d, counters))
    }

    @Test fun onlyCompanyChangedTakesIt() {
        val b = o("""{"name":"A"}""")
        val r = o("""{"name":"B"}""")
        assertEquals(Decision.TakeRemote(r), ThreeWay.decide(b, b, r, counters))
    }

    @Test fun onlyPhoneChangedSendsIt() {
        val b = o("""{"name":"A"}""")
        val l = o("""{"name":"B"}""")
        assertEquals(Decision.SendLocal(l), ThreeWay.decide(b, l, b, counters))
    }

    @Test fun aRecordMissingHereIsNotADeletion() {
        val b = o("""{"name":"A"}""")
        assertEquals(Decision.TakeRemote(b), ThreeWay.decide(b, null, b, counters))
    }

    @Test fun newOnBothSidesFromNothing() {
        val l = o("""{"name":"A"}""")
        assertEquals(Decision.SendLocal(l), ThreeWay.decide(null, l, null, counters))
    }

    @Test fun twoSalesOfTheSameSizeAddUp() {
        val b = o("""{"stock":{"L":5,"XL":2},"updatedAt":1}""")
        val l = o("""{"stock":{"L":3,"XL":2},"updatedAt":2}""") // sold 2 L here
        val r = o("""{"stock":{"L":4,"XL":1},"updatedAt":3}""") // sold 1 L and 1 XL elsewhere
        val m = (ThreeWay.decide(b, l, r, counters) as Decision.Merge).merged
        assertEquals(o("""{"stock":{"L":2,"XL":1},"updatedAt":3}"""), m)
    }

    @Test fun differentFieldsChangedOnEachSideBothSurvive() {
        val b = o("""{"name":"A","category":"X","updatedAt":1}""")
        val l = o("""{"name":"B","category":"X","updatedAt":2}""")
        val r = o("""{"name":"A","category":"Y","updatedAt":3}""")
        val m = (ThreeWay.decide(b, l, r, counters) as Decision.Merge).merged
        assertEquals("B", (m["name"] as JsonPrimitive).content)
        assertEquals("Y", (m["category"] as JsonPrimitive).content)
    }

    @Test fun sameFieldChangedOnBothGoesToTheLaterSave() {
        val b = o("""{"name":"A","updatedAt":1}""")
        val l = o("""{"name":"Local","updatedAt":5}""")
        val r = o("""{"name":"Remote","updatedAt":3}""")
        val m = (ThreeWay.decide(b, l, r, counters) as Decision.Merge).merged
        assertEquals("Local", (m["name"] as JsonPrimitive).content)
    }

    @Test fun aMergeThenPushCountsTheOtherPhonesSaleOnce() {
        val b = o("""{"stock":{"L":5},"remaining":5,"updatedAt":1}""")
        val l = o("""{"stock":{"L":3},"remaining":3,"updatedAt":2}""") // sold 2 here
        val r = o("""{"stock":{"L":4},"remaining":4,"updatedAt":3}""") // sold 1 elsewhere
        val merged = (ThreeWay.decide(b, l, r, counters) as Decision.Merge).merged
        val push = ThreeWay.push(merged, r, counters)
        // 4 in the company, so -2 more leaves 2. Counting from the agreed 5 sent -3.
        assertEquals(mapOf(listOf("stock", "L") to -2L, listOf("remaining") to -2L), push.add)
    }

    @Test fun pushSendsStockAsAnAmountToAdd() {
        val b = o("""{"name":"A","stock":{"L":5,"XL":2}}""")
        val t = o("""{"name":"A","stock":{"L":3,"2XL":4}}""")
        val p = ThreeWay.push(t, b, counters)
        assertNull(p.create)
        assertEquals(mapOf(listOf("stock", "L") to -2L, listOf("stock", "2XL") to 4L), p.add)
        assertEquals(mapOf(listOf("stock", "XL") to null), p.set)
    }

    @Test fun pushCreatesARecordTheCompanyLacks() {
        val t = o("""{"name":"A","stock":{"L":3}}""")
        assertEquals(t, ThreeWay.push(t, null, counters).create)
    }

    @Test fun pushSendsOnlyFieldsThatDifferFromTheCompany() {
        val r = o("""{"name":"A","category":"X","remaining":4}""")
        val t = o("""{"name":"B","category":"X","remaining":2}""")
        val p = ThreeWay.push(t, r, counters)
        assertEquals(mapOf(listOf("name") to JsonPrimitive("B")), p.set)
        assertEquals(mapOf(listOf("remaining") to -2L), p.add)
    }

    // Offline: 6 made 10, the app closed, reopened, 10 made 9, then the internet came back.
    @Test fun aSendDeliveredAfterARestartIsNotCountedAgain() {
        val before = o("""{"stock":{"S":6},"updatedAt":1}""")
        val sent = ThreeWay.Sent(target = o("""{"stock":{"S":10},"updatedAt":2}"""), before = before)
        val now = o("""{"stock":{"S":9},"updatedAt":3}""")
        val company = o("""{"stock":{"S":10},"updatedAt":2}""")

        val base = ThreeWay.baseAfter(sent, before, company)
        assertEquals(Decision.SendLocal(now), ThreeWay.decide(base, now, company, counters))
        assertEquals(mapOf(listOf("stock", "S") to -1L), ThreeWay.push(now, company, counters).add)
    }

    @Test fun anotherPhonesSaleBesideASendDeliveredAfterARestartCountsOnce() {
        val before = o("""{"stock":{"S":6},"updatedAt":1}""")
        val sent = ThreeWay.Sent(target = o("""{"stock":{"S":10},"updatedAt":2}"""), before = before)
        val now = o("""{"stock":{"S":9},"updatedAt":3}""")
        val company = o("""{"stock":{"S":8},"updatedAt":4}""") // the 4 arrived, and 2 were sold elsewhere

        val merged = (ThreeWay.decide(ThreeWay.baseAfter(sent, before, company), now, company, counters) as Decision.Merge).merged
        assertEquals(o("""{"S":7}"""), merged["stock"])
    }

    @Test fun aSendThatNeverArrivedIsWorkedOutAgain() {
        val before = o("""{"stock":{"S":6},"updatedAt":1}""")
        val sent = ThreeWay.Sent(target = o("""{"stock":{"S":10},"updatedAt":2}"""), before = before)

        assertEquals(before, ThreeWay.baseAfter(sent, before, before))
        assertNull(ThreeWay.baseAfter(ThreeWay.Sent(o("""{"name":"A"}"""), null), null, null))
    }

    // Agreed 10, sold 1 here (9), sold 2 elsewhere (8): merged to 7, and then the app closed
    // before anything left. What was merged is on the phone, so the company's 8 is the base.
    @Test fun aMergeThatNeverLeftIsSentOnceMoreNotMergedAgain() {
        val company = o("""{"stock":{"S":8},"updatedAt":3}""")
        val merged = (
            ThreeWay.decide(o("""{"stock":{"S":10},"updatedAt":1}"""), o("""{"stock":{"S":9},"updatedAt":2}"""), company, counters)
                as Decision.Merge
            ).merged
        assertEquals(o("""{"S":7}"""), merged["stock"])

        val base = ThreeWay.baseAfter(ThreeWay.Sent(merged, before = company), base = company, remote = company)
        assertEquals(Decision.SendLocal(merged), ThreeWay.decide(base, merged, company, counters))
    }
}
