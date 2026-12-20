package io.github.alexpitcher.railwaylink.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class JxTest {
    private static JsonObject j(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    @Test void missingNullAndWrongTypedFieldsReadAsZeroWithoutThrowing() {
        assertEquals(0, Jx.i(j("{}"), "x"));
        assertEquals(0, Jx.i(j("{\"x\":null}"), "x"));
        assertEquals(0, Jx.i(j("{\"x\":\"seven\"}"), "x"));
        assertEquals(0, Jx.i(j("{\"x\":{\"a\":1}}"), "x"));
        assertEquals(0, Jx.i(null, "x"));
        assertEquals(7, Jx.i(j("{\"x\":7}"), "x"));
        assertEquals(5_000_000_000L, Jx.l(j("{\"x\":5000000000}"), "x"));
    }

    @Test void aMissingRectangleIsNotTheOrigin() {
        assertFalse(Jx.hasBox(j("{\"minX\":0,\"minZ\":0}")));
        assertFalse(Jx.hasBox(j("{\"minX\":0,\"minZ\":0,\"maxX\":null,\"maxZ\":4}")));
        assertFalse(Jx.hasBox(null));
        assertTrue(Jx.hasBox(j("{\"minX\":0,\"minZ\":0,\"maxX\":0,\"maxZ\":0}")));   // a real box at the origin is still a box
    }

    @Test void stringsReadAsEmptyWhenMissingNullOrNotAPrimitive() {
        assertEquals("", Jx.str(j("{}"), "x"));
        assertEquals("", Jx.str(j("{\"x\":null}"), "x"));   // the server's addProperty(k, (String) null) writes a JSON null
        assertEquals("", Jx.str(j("{\"x\":{\"a\":1}}"), "x"));
        assertEquals("", Jx.str(j("{\"x\":[1]}"), "x"));
        assertEquals("", Jx.str(null, "x"));
        assertEquals("route", Jx.str(j("{\"x\":\"route\"}"), "x"));
        assertEquals("7", Jx.str(j("{\"x\":7}"), "x"));
    }
}
