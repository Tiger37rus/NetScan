package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;

public class WindowSpacingTest {
    @Test public void portraitDropsOldSideBar(){
        assertArrayEquals(new int[]{0,48,0,69},WindowSpacing.resolve(576,1280,true,0,48,69,69,0,0,0,0));
    }
    @Test public void reverseRotationKeepsCutout(){
        assertArrayEquals(new int[]{12,51,0,69},WindowSpacing.resolve(576,1280,true,69,48,0,69,12,51,0,0));
    }
    @Test public void landscapeKeepsNavigation(){
        assertArrayEquals(new int[]{0,0,69,0},WindowSpacing.resolve(1280,576,true,0,0,69,0,0,0,0,0));
    }
    @Test public void tabletKeepsSideBar(){
        assertArrayEquals(new int[]{0,40,80,0},WindowSpacing.resolve(1200,1900,false,0,40,80,0,0,0,0,0));
    }
    @Test public void keyboardAndGestureInsets(){
        assertArrayEquals(new int[]{0,48,0,540},WindowSpacing.resolve(576,1280,true,0,48,0,540,0,0,0,20));
    }
}
