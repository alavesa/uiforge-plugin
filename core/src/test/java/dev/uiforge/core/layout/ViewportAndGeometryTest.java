package dev.uiforge.core.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.uiforge.core.model.Carrier;
import org.junit.jupiter.api.Test;

class ViewportAndGeometryTest {

    @Test
    void windowToViewportReplicatesCalculateScale() {
        Viewport auto = Viewport.forWindow(1920, 1080, 0);
        assertEquals(480, auto.width(), "1920/4");
        assertEquals(270, auto.height());
        Viewport small = Viewport.forWindow(1280, 720, 0);
        assertEquals(427, small.width(), "scale 3: ceil(1280/3)");
        assertEquals(240, small.height());
        Viewport forced = Viewport.forWindow(1920, 1080, 2);
        assertEquals(960, forced.width());
        Viewport tiny = Viewport.forWindow(640, 480, 0);
        assertEquals(320, tiny.width(), "exactly 320x240 is still allowed at scale 2");
        assertEquals(400, Viewport.forWindow(400, 300, 0).width(), "cannot scale below 320x240");
    }

    @Test
    void carrierGeometryFromClientConstants() {
        Viewport vp = new Viewport(400, 300, true);
        CarrierGeometry boss0 = CarrierGeometry.bossBar(vp, 0);
        assertEquals(200, boss0.originX());
        assertEquals(3, boss0.originY());
        assertEquals(3 + 19, CarrierGeometry.bossBar(vp, 1).originY());
        assertEquals(300 - 68, CarrierGeometry.actionBar(vp).originY());
        CarrierGeometry title = CarrierGeometry.title(vp);
        assertEquals(150 - 40, title.originY());
        assertEquals(4, title.scale());
        assertEquals(Carrier.TITLE.clientScale(), title.scale());
        assertEquals(150 + 10, CarrierGeometry.subtitle(vp).originY());
        assertEquals(5, CarrierGeometry.bossBarSlots(vp), "12,31,50,69,88 < 100");
    }

    @Test
    void scaleStepsQuantiseToNearest() {
        ScaleSteps steps = new ScaleSteps(java.util.List.of(1.0, 0.5, 2.0));
        assertEquals(0.5, steps.quantize(0.7));
        assertEquals(1.0, steps.quantize(0.76));
        assertEquals(2.0, steps.quantize(9));
        assertEquals(0.5, steps.quantize(0.75), "ties go to the smaller step");
    }
}
