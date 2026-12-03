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
}
