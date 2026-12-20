package com.jucun.core

import com.jucun.core.scanner.*
import com.jucun.core.classification.ScanMode
import com.jucun.core.model.FileInfo
import org.junit.Assert.*
import org.junit.Test

class ScanJourneyTest {
    private val categories=setOf("学业","生活")
    private val ready=FileInfo("f","报告.pdf","file:///src/a","file:///src","application/pdf",
        100,1000,"学业",sha256="digest",classificationStatus="CLASSIFIED")
    private val pending=ready.copy(uri="file:///src/b",category="未分类",classificationStatus="NEEDS_REVIEW")
    private fun preview(f:FileInfo=ready,move:Boolean=true)=ArchivePreviewItem(f.uri,f.name,f.category,"学业",f.parentUri,"file:///dest",move)
    private val mixed=reviewPlan(listOf(ready,pending),categories,false)

    @Test fun modeDescriptionsAreOneSentence() {
        ScanMode.values().forEach { mode ->
            assertTrue(mode.description.endsWith("。"))
            assertEquals(1,mode.description.count { it=='。' })
        }
    }
    @Test fun partialResultsOnlyMoveVerifiedRows() {
        assertEquals(NextAction.PICK_TARGET,mixed.next)
        assertEquals(listOf(ready),mixed.movable)
        assertEquals(listOf(pending),mixed.pending)
        assertEquals(listOf(ready),selectedForMove(mixed,listOf(preview()),setOf(ready.uri)))
        assertTrue(selectedForMove(mixed,listOf(preview(),preview(pending)),setOf(pending.uri)).isEmpty())
    }
    @Test fun allUncertainGoesToCorrection() {
        assertEquals(NextAction.CHOOSE_LABEL,reviewPlan(listOf(pending),categories,false).next)
        assertEquals(NextAction.CHOOSE_LABEL,reviewPlan(listOf(ready),setOf("生活"),false).next)
        assertEquals(NextAction.PICK_TARGET,reviewPlan(listOf(pending.copy(category="学业",classificationStatus="CLASSIFIED")),categories,false).next)
    }
    @Test fun galleryDoesNotOfferDirectMove() {
        val plan=reviewPlan(listOf(ready),categories,true)
        assertEquals(NextAction.SCAN_FOLDER,plan.next)
        assertTrue(selectedForMove(plan,listOf(preview()),setOf(ready.uri)).isEmpty())
    }
    @Test fun legacyMissingVerificationRequiresRescan() {
        assertEquals(NextAction.RESCAN,reviewPlan(listOf(ready.copy(sha256=null),ready.copy(parentUri=null)),categories,false).next)
    }
    @Test fun uncheckedStaleAndAlreadyInPlaceStayPut() {
        assertTrue(selectedForMove(mixed,listOf(preview()),emptySet()).isEmpty())
        assertTrue(selectedForMove(mixed,listOf(preview()),setOf(ready.uri,"missing")).isEmpty())
        assertTrue(selectedForMove(mixed,listOf(preview(ready,false)),setOf(ready.uri)).isEmpty())
        for (file in listOf(ready.copy(category="生活"),ready.copy(name="new"),ready.copy(parentUri="file:///other"))) {
            assertTrue(selectedForMove(mixed,listOf(preview(file)),setOf(ready.uri)).isEmpty())
        }
    }
    @Test fun reopenedHistoryExcludesOnlyCompletedMovesSinceScan() {
        val t=Ticket("1","batch",false,ready.name,"old","from",ready.parentUri!!,ready.sha256!!,1100,
            moved=ready.uri,synced=true)
        val done=movedSinceScan(listOf(ready),listOf(t),1000)
        assertEquals(setOf(ready.uri),done)
        assertEquals(NextAction.FINISHED,reviewPlan(listOf(ready),categories,false,done).next)
        assertEquals(NextAction.CHOOSE_LABEL,reviewPlan(listOf(ready,pending),categories,false,done).next)
        for (bad in listOf(t.copy(time=100),t.copy(trash=true),t.copy(digest="other"),t.copy(synced=false),t.copy(restoring=true))) {
            assertTrue(movedSinceScan(listOf(ready),listOf(bad),1000).isEmpty())
        }
        assertEquals(NextAction.PICK_TARGET,reviewPlan(listOf(ready),categories,false,emptySet()).next)
    }
    @Test fun countDuplicatesOncePerAdditionalCopy() {
        val log=listOf(ready,ready.copy(uri="other"),ready.copy(uri="unique",sha256="other"),pending.copy(sha256=null))
        assertEquals(100L,duplicateSavings(log))
        assertEquals(0L,duplicateSavings(emptyList()))
    }
}
