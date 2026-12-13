package com.projectorguy.app;
import org.junit.Test;import static org.junit.Assert.*;
public class Projector360EditionTest {
 @Test public void identifiesObservedWhite(){assertEquals("white",Projector360Edition.identify("uiw4068pxm","sun50iw15p1","BL360_H723_211_720_V1.5"));}
 @Test public void identifiesObservedBlack(){assertEquals("black",Projector360Edition.identify("adt3","sun50iw15p1","BL360_H723_211_720_V1.8"));}
 @Test public void doesNotUseFirmwareVersionAsColour(){assertEquals("white",Projector360Edition.identify("uiw4068pxm","sun50iw15p1","BL360_H723_211_720_V1.8"));}
 @Test public void refusesGenericAdt3(){assertEquals("unknown",Projector360Edition.identify("adt3","sun50iw15p1","stock"));}
 @Test public void refusesUnverifiedHardware(){assertEquals("unknown",Projector360Edition.identify("adt3","amlogic","BL360_H723_211_720_V1.8"));assertEquals("unknown",Projector360Edition.identify("other","sun50iw15p1","BL360_H723_211_720_V1.8"));}
}
