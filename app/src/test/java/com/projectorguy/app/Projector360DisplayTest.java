package com.projectorguy.app;import org.junit.Test;import static org.junit.Assert.*;
public class Projector360DisplayTest {
 @Test public void readsNoOverride()throws Exception{assertEquals("default",Projector360Display.parseOverride("ChangeId(265464455; name=OVERRIDE_ANY_ORIENTATION; disabled; overridable)",265464455));}
 @Test public void readsTrueAndFalseExactly()throws Exception{assertEquals("true",Projector360Display.parseOverride("ChangeId(265464455; rawOverrides={other.app=false, air.ITVMobilePlayer=true}; overridable)",265464455));assertEquals("false",Projector360Display.parseOverride("ChangeId(265464455; rawOverrides={air.ITVMobilePlayer=false}; overridable)",265464455));}
 @Test public void ignoresOtherPackages()throws Exception{assertEquals("default",Projector360Display.parseOverride("ChangeId(265464455; rawOverrides={other.app=true}; overridable)",265464455));}
 @Test(expected=java.io.IOException.class)public void rejectsUnknownChange()throws Exception{Projector360Display.parseOverride("ChangeId(123; disabled)",265464455);}
}