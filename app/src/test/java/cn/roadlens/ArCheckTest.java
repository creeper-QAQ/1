package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;
import static cn.roadlens.ArCheck.Step.*;

public class ArCheckTest {
    @Test public void doNotLaunchInstallerOnUnknownOrUnsupported() {
        assertEquals(WAIT, ArCheck.next("UNKNOWN_CHECKING",false,false,false,290));
        assertEquals(SHOW, ArCheck.next("UNKNOWN_CHECKING",false,false,false,8100));
        for(String s:new String[]{"UNKNOWN_TIMED_OUT","UNKNOWN_ERROR","UNSUPPORTED_DEVICE_NOT_CAPABLE","other"})
            assertEquals(SHOW,ArCheck.next(s,false,false,false,10));
    }
    @Test public void noLaunchFromDiagnosticsOrDisabledService() {
        for(String s:new String[]{"SUPPORTED_INSTALLED","SUPPORTED_NOT_INSTALLED","SUPPORTED_APK_TOO_OLD"}){
            assertEquals(SHOW,ArCheck.next(s,false,true,false,10));
            assertEquals(SHOW,ArCheck.next(s,true,false,false,10));
            assertEquals(REQUEST,ArCheck.next(s,false,false,false,10));
        }
    }
    @Test public void waitForStoreThenVerifyWithoutRestartingIt() {
        assertEquals(WAIT, ArCheck.next("SUPPORTED_NOT_INSTALLED",false,false,true,0));
        assertEquals(WAIT, ArCheck.next("SUPPORTED_APK_TOO_OLD",false,false,true,1400));
        assertEquals(VERIFY, ArCheck.next("SUPPORTED_INSTALLED",false,false,true,1600));
        assertEquals(VERIFY, ArCheck.next("SUPPORTED_NOT_INSTALLED",false,false,true,4000));
        assertEquals(REQUEST, ArCheck.next("SUPPORTED_INSTALLED",false,false,false,0));
    }
    @Test public void pendingUpdateSurvivesCancelledStoreReturn() {
        String cancelled="UnavailableUserDeclinedInstallationException";
        assertEquals("SUPPORTED_APK_TOO_OLD",ArCheck.reason("SUPPORTED_APK_TOO_OLD",cancelled));
        assertEquals(cancelled,ArCheck.reason("SUPPORTED_INSTALLED",cancelled));
        assertEquals("CameraNotAvailableException",ArCheck.reason("SUPPORTED_APK_TOO_OLD","CameraNotAvailableException"));
    }
    @Test public void cancellationDoesNotAssumeMissingServiceOrUserFault() {
        String error="UnavailableUserDeclinedInstallationException";
        assertTrue(ArCheck.summary(error,true).contains("已安装"));
        assertFalse(ArCheck.summary(error,false).contains("已安装"));
        assertTrue(ArCheck.advice(error,true).contains("重新检测"));
        assertFalse(ArCheck.summary(error,true).contains("拒绝"));
        assertNotEquals(ArCheck.summary("NO_DEPTH",true),ArCheck.summary(error,true));
    }
}
