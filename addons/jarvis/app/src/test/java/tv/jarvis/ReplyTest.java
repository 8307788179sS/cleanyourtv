package tv.jarvis;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReplyTest {

    @Test
    public void openAppAndVolume() {
        Reply r = Reply.parse("{\"say\":\"Netflix khol raha hoon.\",\"action\":{\"type\":\"open_app\",\"app\":\"Netflix\"}}");
        assertEquals(Reply.Type.OPEN_APP, r.type);
        assertEquals("Netflix", r.app);
        assertEquals("Netflix khol raha hoon.", r.say);
        Reply v = Reply.parse("{\"say\":\"Volume 10.\",\"action\":{\"type\":\"volume\",\"op\":\"set\",\"level\":10}}");
        assertEquals(Reply.Type.VOLUME, v.type);
        assertEquals(10, v.level);
    }

    @Test
    public void textAroundTheJsonIsIgnored() {
        Reply r = Reply.parse("Sure!\n{\"say\":\"Home pe chalte hain.\",\"action\":{\"type\":\"home\"}} thanks");
        assertEquals(Reply.Type.HOME, r.type);
    }

    @Test
    public void anythingOutsideTheWhitelistIsDropped() {
        assertEquals(Reply.Type.NONE, Reply.parse("{\"say\":\"x\",\"action\":{\"type\":\"factory_reset\"}}").type);
        assertEquals(Reply.Type.NONE, Reply.parse("{\"say\":\"x\",\"action\":{\"type\":\"volume\",\"op\":\"set\",\"level\":500}}").type);
        assertEquals(Reply.Type.NONE, Reply.parse("{\"say\":\"x\",\"action\":{\"type\":\"media\",\"key\":\"rm -rf\"}}").type);
        assertEquals(Reply.Type.NONE, Reply.parse("{\"say\":\"x\",\"action\":{\"type\":\"open_app\"}}").type);
    }

    @Test
    public void plainTextIsJustSaid() {
        Reply r = Reply.parse("Netflix 20 November ko renew hoga.");
        assertEquals(Reply.Type.NONE, r.type);
        assertEquals("Netflix 20 November ko renew hoga.", r.say);
    }
}
