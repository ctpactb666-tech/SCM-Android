package com.scm.party

import org.junit.Assert.assertEquals
import org.junit.Test

class ScmOverlayNavPolicyTest {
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
}
