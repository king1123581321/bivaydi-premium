package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteParserTest {

    @Test
    fun deepLink_latLonName() {
        val r = RouteParser.parseDeepLink("byddilink://route?lat=41.0428&lon=29.0083&name=Ev%20Adresi")!!
        assertEquals(41.0428, r.latitude, 1e-9)
        assertEquals(29.0083, r.longitude, 1e-9)
        assertEquals("Ev Adresi", r.name)
    }

    @Test
    fun deepLink_destAndAliases() {
        assertEquals(40.99, RouteParser.parseDeepLink("byddilink://route?dest=40.99,29.12")!!.latitude, 1e-9)
        assertEquals(32.85, RouteParser.parseDeepLink("byddilink://route?latitude=39.93&lng=32.85")!!.longitude, 1e-9)
    }

    @Test
    fun deepLink_rejectsInvalid() {
        assertNull(RouteParser.parseDeepLink(null))
        assertNull(RouteParser.parseDeepLink("byddilink://route?lat=95&lon=29"))
        assertNull(RouteParser.parseDeepLink("byddilink://route?lat=abc&lon=29"))
        assertNull(RouteParser.parseDeepLink("byddilink://other?lat=41&lon=29"))
        assertNull(RouteParser.parseDeepLink("https://example.com/route?lat=41&lon=29"))
        assertNull(RouteParser.parseDeepLink("byddilink://route?lat=0&lon=0"))
    }

    @Test
    fun geoUris() {
        val a = RouteParser.parseDeepLink("geo:41.04,29.01")!!
        assertEquals(41.04, a.latitude, 1e-9)
        val b = RouteParser.parseDeepLink("geo:0,0?q=41.05,29.02(Ofis)")!!
        assertEquals(29.02, b.longitude, 1e-9)
        assertEquals("Ofis", b.name)
        assertNull(RouteParser.parseDeepLink("geo:0,0?q=Kadikoy"))
    }

    @Test
    fun httpBody_jsonAndForm() {
        assertEquals("Şarj", RouteParser.parseBody("""{"lat":41.1,"lon":29.1,"name":"Şarj"}""")!!.name)
        assertNotNull(RouteParser.parseBody("lat=41.1&lon=29.1"))
        assertNull(RouteParser.parseBody("""{"lat":"x"}"""))
        assertNull(RouteParser.parseBody(""))
    }

    @Test
    fun osrmResponse() {
        val json = """
        {"code":"Ok","routes":[{"distance":1234.5,"duration":180.2,
          "geometry":{"type":"LineString","coordinates":[[29.00,41.00],[29.01,41.01],[29.02,41.02]]},
          "legs":[{"steps":[
            {"distance":500,"name":"Barbaros Bulvarı","maneuver":{"type":"depart","location":[29.00,41.00]}},
            {"distance":400,"name":"","ref":"D100","maneuver":{"type":"turn","modifier":"left","location":[29.01,41.01]}},
            {"distance":300,"name":"Meydan","maneuver":{"type":"roundabout","modifier":"right","exit":3,"location":[29.015,41.015]}},
            {"distance":0,"name":"Hedef","maneuver":{"type":"arrive","location":[29.02,41.02]}}
          ]}]}]}
        """
        val r = RouteParser.parseOsrm(json)!!
        assertEquals(1234.5, r.distanceM, 1e-9)
        assertEquals(3, r.coordinates.size)
        assertEquals(41.01 to 29.01, r.coordinates[1])
        assertEquals(4, r.steps.size)
        assertEquals(Maneuver.LEFT, r.steps[1].maneuver)
        assertEquals("D100", r.steps[1].street)
        assertEquals(Maneuver.ROUNDABOUT, r.steps[2].maneuver)
        assertEquals(3, r.steps[2].roundaboutExit)
        assertEquals(Maneuver.ARRIVE, r.steps[3].maneuver)
        assertNull(RouteParser.parseOsrm("""{"code":"NoRoute","routes":[]}"""))
        assertNull(RouteParser.parseOsrm("bozuk"))
    }

    @Test
    fun maneuverMapping() {
        assertEquals(Maneuver.SLIGHT_RIGHT, RouteParser.osrmManeuver("turn", "slight right"))
        assertEquals(Maneuver.UTURN, RouteParser.osrmManeuver("continue", "uturn"))
        assertEquals(Maneuver.ROUNDABOUT, RouteParser.osrmManeuver("rotary", "left"))
        assertEquals(Maneuver.STRAIGHT, RouteParser.osrmManeuver("new name", "straight"))
    }

    @Test
    fun overpassResponse() {
        val json = """
        {"elements":[
          {"type":"node","id":1,"lat":41.0,"lon":29.0,
           "tags":{"amenity":"charging_station","name":"ZES Kanyon","operator":"ZES","capacity":"4",
                   "socket:type2_combo":"2","socket:type2":"2","socket:type2_combo:output":"180 kW","socket:chademo":"no"}},
          {"type":"way","id":2,"center":{"lat":41.1,"lon":29.1},"tags":{"amenity":"charging_station","operator":"Trugo"}},
          {"type":"way","id":3,"tags":{"amenity":"charging_station"}}
        ]}
        """
        val list = RouteParser.parseOverpass(json)
        assertEquals(2, list.size)
        val zes = list[0]
        assertEquals("ZES Kanyon", zes.name)
        assertEquals(4, zes.capacity)
        assertEquals(listOf("CCS2 (DC) ×2", "Type 2 (AC) ×2"), zes.sockets)
        assertEquals("Trugo", list[1].name)
        assertEquals(41.1, list[1].latitude, 1e-9)
        assertTrue(RouteParser.parseOverpass("{}").isEmpty())
    }

    @Test
    fun overpassQueryContainsAround() {
        val q = OverpassClient.buildQuery(41.0, 29.0, 5000)
        assertTrue(q.contains("""node["amenity"="charging_station"](around:5000,41.000000,29.000000)"""))
        assertTrue(q.startsWith("[out:json]"))
    }

    @Test
    fun nominatim() {
        val r = RouteParser.parseNominatim("""[{"lat":"41.0","lon":"29.0","display_name":"Kadıköy"}]""")
        assertEquals("Kadıköy", r.single().name)
    }
}
