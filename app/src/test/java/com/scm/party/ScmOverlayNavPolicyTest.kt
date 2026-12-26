package com.scm.party

import org.junit.Assert.assertEquals
import org.junit.Test

class ScmOverlayNavPolicyTest {
    @Test fun adaptiveLayoutBoundariesRemainStable(){
        assertEquals(false,useSideNavigation(359,800))
        assertEquals(false,useSideNavigation(559,320))
        assertEquals(true,useSideNavigation(560,320))
        assertEquals(false,useSideNavigation(719,480))
        assertEquals(true,useSideNavigation(720,480))
        assertEquals(false,useRoundColumns(599))
        assertEquals(true,useRoundColumns(600))
        assertEquals(1,dialogWidth(20,false))
        assertEquals(336,dialogWidth(360,false))
        assertEquals(552,dialogWidth(600,true))
        assertEquals(780,dialogWidth(1200,true))
        assertEquals(false,useCompactPlaces(275,1f))
        assertEquals(true,useCompactPlaces(276,1.2f))
        assertEquals(false,useCompactPlaces(390,1.3f))
    }

    @Test fun restoredSessionNeverShowsPasswordSetupDuringStatusRefresh(){
        assertEquals(false,scmPasswordSetupRequired(null,false,false,false))
        assertEquals(false,scmPasswordSetupRequired(false,false,false,false))
        assertEquals(false,scmPasswordSetupRequired(true,false,false,false))
        assertEquals(false,scmPasswordSetupRequired(null,true,false,false))
        assertEquals(false,scmPasswordSetupRequired(null,false,false,true))
        assertEquals(true,scmPasswordSetupRequired(false,false,false,true))
        assertEquals(false,scmPasswordSetupRequired(true,false,false,true))
        assertEquals(false,scmPasswordSetupRequired(false,true,false,true))
        assertEquals(true,scmPasswordSetupRequired(true,false,true,true))
    }
    @Test fun headerActionsAdaptToWindowAndFontScale(){
        assertEquals(true,scmStackHeaderActions(320,1f,true))
        assertEquals(false,scmStackHeaderActions(360,1f,true))
        assertEquals(false,scmStackHeaderActions(320,1f,false))
        assertEquals(true,scmStackHeaderActions(360,1.3f,true))
        assertEquals(false,scmStackHeaderActions(600,1.5f,true))
    }
    @Test fun rosterFitsSafeAreaAndCompactFoldViewports(){
        assertEquals(36,ScmOverlayGeometry.rosterExtent(320,36))
        assertEquals(20,ScmOverlayGeometry.rosterExtent(20,36))
        assertEquals(312,ScmOverlayGeometry.rosterExtent(320,500,8))
        assertEquals(172,ScmOverlayGeometry.rosterExtent(180,390,8))
        assertEquals(1,ScmOverlayGeometry.rosterExtent(4,390,8))
        assertEquals(true,ScmOverlayGeometry.rosterWholeScroll(240,1f))
        assertEquals(false,ScmOverlayGeometry.rosterWholeScroll(390,1f))
        assertEquals(true,ScmOverlayGeometry.rosterWholeScroll(390,1.5f))
        assertEquals(false,ScmOverlayGeometry.rosterWholeScroll(460,1.5f))
    }
    @Test fun sixStaffTabsRemainReadable(){
        assertEquals(2,ScmOverlayGeometry.navRows(340,340,6))
        assertEquals(1,ScmOverlayGeometry.navRows(560,320,6))
        assertEquals(0,ScmOverlayGeometry.navRows(270,200,6))
        assertEquals(0,ScmOverlayGeometry.navRows(200,340,6))
    }
    @Test fun ordinaryUserTabsFitCompactPanel(){
        assertEquals(1,ScmOverlayGeometry.navRows(270,340,3))
        assertEquals(2,ScmOverlayGeometry.navRows(200,340,3))
    }
    @Test fun fivePremiumTabsAdaptToPortraitLandscapeAndLargeScreens(){
        assertEquals(1,ScmOverlayGeometry.navRows(480,240,5))
        assertEquals(2,ScmOverlayGeometry.navRows(340,340,5))
        assertEquals(0,ScmOverlayGeometry.navRows(340,190,5))
        assertEquals(0,ScmOverlayGeometry.navRows(220,280,5))
    }
    @Test fun receiptTicketWordingUsesRussianPlural(){
        assertEquals("билет",receiptTicketLabel(1))
        assertEquals("билета",receiptTicketLabel(4))
        assertEquals("билетов",receiptTicketLabel(11))
        assertEquals("билетов",receiptTicketLabel(25))
    }
    @Test fun liveOverlayBudgetsKeepControlsReachable(){
        assertEquals(2,ScmOverlayGeometry.navigationRows(340,340,5,1f,false))
        assertEquals(0,ScmOverlayGeometry.navigationRows(340,270,5,1f,false))
        assertEquals(0,ScmOverlayGeometry.navigationRows(340,340,5,1f,true))
        assertEquals(1,ScmOverlayGeometry.navigationRows(540,320,5,1f,false))
        assertEquals(0,ScmOverlayGeometry.navigationRows(540,320,5,1.5f,false))
        assertEquals(true,ScmOverlayGeometry.splitRadioControls(320,1f))
        assertEquals(true,ScmOverlayGeometry.splitRadioControls(480,1.5f))
        assertEquals(false,ScmOverlayGeometry.splitRadioControls(480,1f))
        assertEquals(true,ScmOverlayGeometry.scrollWholePanel(180,1f))
        assertEquals(true,ScmOverlayGeometry.scrollWholePanel(300,1.5f))
        assertEquals(false,ScmOverlayGeometry.scrollWholePanel(360,1f))
        assertEquals(false,ScmOverlayGeometry.pinRadioControls(300,1f,true))
        assertEquals(true,ScmOverlayGeometry.pinRadioControls(360,1f,true))
        assertEquals(false,ScmOverlayGeometry.pinRadioControls(360,1.5f,false))
    }
    @Test fun delayedOverlayResultsNeverOverwriteCurrentPanel(){
        fun allowed(expanded:Boolean=true,dock:Boolean=false,staff:Boolean=true,tab:String="roster",slot:Int=2,revision:Long=8)=
            ScmOverlayGeometry.acceptsRefresh(expanded,dock,staff,tab,slot,revision,"roster",2,8L)
        assertEquals(true,allowed())
        assertEquals(false,allowed(expanded=false))
        assertEquals(false,allowed(dock=true))
        assertEquals(false,allowed(staff=false))
        assertEquals(false,allowed(tab="chat"))
        assertEquals(false,allowed(slot=1))
        assertEquals(false,allowed(revision=9L))
    }
    @Test fun fallbackPollingBackoffRemainsBounded(){
        assertEquals(15000L,scmBackgroundPollDelay(0))
        assertEquals(30000L,scmBackgroundPollDelay(1))
        assertEquals(60000L,scmBackgroundPollDelay(2))
        assertEquals(120000L,scmBackgroundPollDelay(3))
        assertEquals(120000L,scmBackgroundPollDelay(100))
    }
}
