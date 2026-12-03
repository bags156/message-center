package io.github.bags156.messagecenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class HourlyUnreadLayoutTest {
    private HourlyUnreadLayout.Box place(int[] cutout,boolean camera,int w,int h,int x,int y){
        return HourlyUnreadLayout.place(400,800,32,24,6,48,cutout,camera,w,h,x,y);
    }
    @Test public void defaultStaysBelowStatusBar(){
        HourlyUnreadLayout.Box b=place(new int[]{188,0,212,30},false,236,48,0,0);
        assertFalse(b.camera);assertTrue(b.y>=32);assertEquals(48,b.touchHeight);
    }
    @Test public void cameraIsCoveredByBackgroundButNotControls(){
        int[] cutout={188,0,212,30};HourlyUnreadLayout.Box b=place(cutout,true,236,48,0,0);
        assertTrue(b.camera);assertTrue(b.x<=cutout[0]&&b.x+b.width>=cutout[2]);assertTrue(b.y<=cutout[1]&&b.y+b.height>=cutout[3]);
        assertClear(b,cutout);
    }
    @Test public void sideCameraAndOffsetsKeepControlsClear(){
        for(int[] cutout:new int[][]{{12,0,40,30},{360,0,388,30},{188,0,212,30}})
            for(int x:new int[]{-160,0,160}){HourlyUnreadLayout.Box b=place(cutout,true,180,36,x,0);if(b.camera)assertClear(b,cutout);assertOnScreen(b);}
    }
    @Test public void movingBelowCameraRestoresFullContentArea(){
        HourlyUnreadLayout.Box b=place(new int[]{188,0,212,30},true,236,48,0,80);
        assertFalse(b.camera);assertTrue(b.contentWidth>100);
    }
    @Test public void narrowVisualPillKeepsLargeTouchArea(){
        HourlyUnreadLayout.Box b=place(null,false,160,28,0,0);
        assertEquals(28,b.height);assertEquals(48,b.touchHeight);assertEquals(48,b.closeWidth);
    }
    @Test public void oversizedSettingsAndExtremeOffsetsStayOnScreen(){
        for(int x:new int[]{-10000,10000})for(int y:new int[]{-10000,10000}){
            HourlyUnreadLayout.Box b=place(null,false,10000,10000,x,y);assertOnScreen(b);
        }
    }
    @Test public void wideNotchGetsEnoughWidthForBothSides(){
        int[] cutout={145,0,255,34};HourlyUnreadLayout.Box b=place(cutout,true,140,28,0,0);
        assertTrue(b.width>140);assertClear(b,cutout);assertOnScreen(b);
    }
    @Test public void veryWideNotchFallsBackBelowTheOpening(){
        HourlyUnreadLayout.Box b=place(new int[]{40,0,360,34},true,140,28,0,0);
        assertFalse(b.camera);assertTrue(b.y>=34);assertOnScreen(b);
    }
    @Test public void manuallyMovingIntoCameraStillKeepsControlsClear(){
        int[] cutout={188,0,212,30};HourlyUnreadLayout.Box b=place(cutout,false,236,48,0,-80);
        assertTrue(b.camera);assertClear(b,cutout);
    }
    private void assertOnScreen(HourlyUnreadLayout.Box b){assertTrue(b.x>=0&&b.x+b.width<=400);assertTrue(b.y>=0&&b.y+b.touchHeight<=800-24);}
    private void assertClear(HourlyUnreadLayout.Box b,int[] cutout){
        int textLeft=b.x+b.contentX,textRight=textLeft+b.contentWidth,closeLeft=b.x+b.closeX,closeRight=closeLeft+b.closeWidth;
        assertTrue("Text crosses camera",b.contentWidth==0||textRight<=cutout[0]||textLeft>=cutout[2]);
        assertTrue("Close crosses camera",closeRight<=cutout[0]||closeLeft>=cutout[2]);
        assertTrue("Text crosses close",b.contentWidth==0||textRight<=closeLeft||textLeft>=closeRight);
    }
}
