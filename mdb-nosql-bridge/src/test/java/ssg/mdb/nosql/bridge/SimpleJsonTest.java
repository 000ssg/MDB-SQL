package ssg.mdb.nosql.bridge;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link SimpleJson} — the module's single JSON
 * serializer/deserializer (no external libraries).
 */
class SimpleJsonTest {

    // ------------------------------------------------------------------
    // Serialization
    // ------------------------------------------------------------------

    @Test
    void toJson_scalars() {
        assertThat(SimpleJson.toJson(null)).isEqualTo("null");
        assertThat(SimpleJson.toJson("abc")).isEqualTo("\"abc\"");
        assertThat(SimpleJson.toJson(true)).isEqualTo("true");
        assertThat(SimpleJson.toJson(false)).isEqualTo("false");
        assertThat(SimpleJson.toJson(42L)).isEqualTo("42");
        assertThat(SimpleJson.toJson(42)).isEqualTo("42");
        assertThat(SimpleJson.toJson(1.5)).isEqualTo("1.5");
    }

    @Test
    void toJson_nanAndInfinity_becomeNull() {
        assertThat(SimpleJson.toJson(Double.NaN)).isEqualTo("null");
        assertThat(SimpleJson.toJson(Double.POSITIVE_INFINITY)).isEqualTo("null");
        assertThat(SimpleJson.toJson(Double.NEGATIVE_INFINITY)).isEqualTo("null");
    }

    @Test
    void toJson_stringEscaping() {
        assertThat(SimpleJson.toJson("q\"b\\n\tr")).isEqualTo("\"q\\\"b\\\\n\\tr\"");
        // control characters are escaped as backslash-u sequences
        assertThat(SimpleJson.toJson("ab")).isEqualTo("\"a\\u0001b\"");
    }

    @Test
    void toJson_collections() {
        assertThat(SimpleJson.toJson(List.of(1L, 2L, 3L))).isEqualTo("[1,2,3]");
        assertThat(SimpleJson.toJson(List.of())).isEqualTo("[]");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("a", 1L);
        m.put("b", List.of("x", "y"));
        assertThat(SimpleJson.toJson(m)).isEqualTo("{\"a\":1,\"b\":[\"x\",\"y\"]}");
        assertThat(SimpleJson.toJson(Map.of())).isEqualTo("{}");
    }

    @Test
    void toJson_unknownObject_fallsBackToString() {
        assertThat(SimpleJson.toJson(new Object() {
            @Override
            public String toString() { return "obj"; }
        })).isEqualTo("\"obj\"");
    }

    // ------------------------------------------------------------------
    // Deserialization
    // ------------------------------------------------------------------

    @Test
    void fromJson_scalars() {
        assertThat(SimpleJson.fromJson("null")).isNull();
        assertThat(SimpleJson.fromJson("\"abc\"")).isEqualTo("abc");
        assertThat(SimpleJson.fromJson("true")).isEqualTo(true);
        assertThat(SimpleJson.fromJson("false")).isEqualTo(false);
        assertThat(SimpleJson.fromJson("42")).isEqualTo(42L);
        assertThat(SimpleJson.fromJson("-7")).isEqualTo(-7L);
        assertThat(SimpleJson.fromJson("1.5")).isEqualTo(1.5);
        assertThat(SimpleJson.fromJson("1e3")).isEqualTo(1000.0);
    }

    @Test
    void fromJson_collectionsAndWhitespace() {
        assertThat(SimpleJson.fromJson("[]")).isEqualTo(List.of());
        assertThat(SimpleJson.fromJson("[ 1 , 2 , 3 ]")).isEqualTo(List.of(1L, 2L, 3L));
        assertThat(SimpleJson.fromJson("{}")).isEqualTo(Map.of());

        // nulls inside collections: expect a null-tolerant structure
        // (List.of/Map.of reject nulls, so build the expectation manually)
        List<Object> inner = new ArrayList<>();
        inner.add(true);
        inner.add(null);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("a", 1L);
        expected.put("b", inner);
        assertThat(SimpleJson.fromJson("{ \"a\" : 1 , \"b\" : [ true , null ] }"))
                .isEqualTo(expected);
    }

    @Test
    void fromJson_stringEscapes() {
        assertThat(SimpleJson.fromJson("\"q\\\"b\\\\n\\t\"")).isEqualTo("q\"b\\n\t");
        assertThat(SimpleJson.fromJson("\"a\\u0041b\"")).isEqualTo("aAb");
        assertThat(SimpleJson.fromJson("\"/\"")).isEqualTo("/");
    }

    // ------------------------------------------------------------------
    // Round-trips
    // ------------------------------------------------------------------

    @Test
    void roundTrip_nestedDocument() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("_id", "id-1");
        doc.put("count", 7L);
        doc.put("ratio", 0.5);
        doc.put("ok", true);
        doc.put("tags", List.of("a", "b"));
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("inner", "v");
        doc.put("nested", nested);

        Object back = SimpleJson.fromJson(SimpleJson.toJson(doc));

        assertThat(back).isEqualTo(doc);
    }

    @Test
    void roundTrip_controlCharacters() {
        String s = "line1\nline2\r\nend\ta\b\f";
        assertThat(SimpleJson.fromJson(SimpleJson.toJson(s))).isEqualTo(s);
    }

    // ------------------------------------------------------------------
    // Malformed input
    // ------------------------------------------------------------------

    @Test
    void fromJson_malformedInput_throws() {
        assertThatThrownBy(() -> SimpleJson.fromJson("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("{")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("[1, 2")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("{\"a\": }")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("\"unterminated")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("\"\\u00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SimpleJson.fromJson("tru")).isInstanceOf(IllegalArgumentException.class);
    }
}
