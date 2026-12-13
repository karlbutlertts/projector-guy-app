package com.projectorguy.app;import org.junit.Test;import static org.junit.Assert.*;
public class Projector360ProfileTest {
 @Test public void acceptsVerifiedBlackFirmware(){assertTrue(Projector360Optimisation.matches("adt3","sun50iw15p1",34,"BL360_H723_211_720_V1.8","com.mylove.ui"));}
 @Test public void preservesKnown360Support(){assertTrue(Projector360Optimisation.matches("uiw4068pxm","sun50iw15p1",34,"","com.mylove.ui"));}
 @Test public void refusesUnrelatedAdt3(){assertFalse(Projector360Optimisation.matches("adt3","sun50iw15p1",34,"stock-adt3","com.mylove.ui"));}
 @Test public void refusesWrongHardwareApiAndLauncher(){assertFalse(Projector360Optimisation.matches("adt3","amlogic",34,"BL360_H723_211_720_V1.8","com.mylove.ui"));assertFalse(Projector360Optimisation.matches("adt3","sun50iw15p1",28,"BL360_H723_211_720_V1.8","com.mylove.ui"));assertFalse(Projector360Optimisation.matches("adt3","sun50iw15p1",34,"BL360_H723_211_720_V1.8","other.launcher"));}
}