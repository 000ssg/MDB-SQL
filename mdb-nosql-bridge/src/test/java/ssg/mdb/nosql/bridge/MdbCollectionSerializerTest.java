package ssg.mdb.nosql.bridge;

import org.junit.jupiter.api.Test;
import ssg.pex.nosql.Document;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link MdbCollectionSerializer} — the document ↔ raw-fragment
 * byte layout used by {@code MdbNoSqlDatabase.persistCollection()}.
 */
class MdbCollectionSerializerTest {

    @Test
    void roundTrip_documentsWithMixedFieldTypes() {
        Document d1 = Document.of("_id", "id-1", "name", "alpha", "count", 7L,
                "ratio", 0.5, "ok", true, "tags", List.of("a", "b"));
        Document d2 = Document.of("_id", "id-2", "name", "beta\nline", "count", 0L);

        List<Document> back = MdbCollectionSerializer.deserialize(
                MdbCollectionSerializer.serialize(List.of(d1, d2)));

        assertThat(back).hasSize(2);
        assertThat(back.get(0).id()).isEqualTo("id-1");
        assertThat(back.get(0).get("name")).isEqualTo("alpha");
        assertThat(back.get(0).get("count")).isEqualTo(7L);
        assertThat(back.get(0).get("ratio")).isEqualTo(0.5);
        assertThat(back.get(0).get("ok")).isEqualTo(true);
        assertThat(back.get(0).get("tags")).isEqualTo(List.of("a", "b"));
        assertThat(back.get(1).id()).isEqualTo("id-2");
        assertThat(back.get(1).get("name")).isEqualTo("beta\nline");
    }

    @Test
    void roundTrip_nestedMapField() {
        Document d = Document.of("_id", 1L, "meta", Map.of("nested", "value"));

        List<Document> back = MdbCollectionSerializer.deserialize(
                MdbCollectionSerializer.serialize(List.of(d)));

        assertThat(back).hasSize(1);
        assertThat(back.get(0).id()).isEqualTo("1"); // _id is stored as its string form
        assertThat(back.get(0).get("meta")).isEqualTo(Map.of("nested", "value"));
    }

    @Test
    void roundTrip_emptyDocumentSet() {
        assertThat(MdbCollectionSerializer.deserialize(MdbCollectionSerializer.serialize(List.of())))
                .isEmpty();
    }

    @Test
    void roundTrip_utf8IdsAndValues() {
        Document d = Document.of("_id", "ключ-42", "text", "héllo wörld");

        List<Document> back = MdbCollectionSerializer.deserialize(
                MdbCollectionSerializer.serialize(List.of(d)));

        assertThat(back.get(0).id()).isEqualTo("ключ-42");
        assertThat(back.get(0).get("text")).isEqualTo("héllo wörld");
    }

    @Test
    void serialize_idFieldIsNotPartOfTheJsonDataSection() {
        // The JSON section holds every field EXCEPT _id (the layout contract);
        // _id travels in its own length-prefixed slot.
        byte[] bytes = MdbCollectionSerializer.serialize(
                List.of(Document.of("_id", "only-id")));

        // Walk the layout: count=1, then id slot, then the (empty map) JSON slot
        // (lengths are big-endian — the ByteBuffer default)
        int pos = 4;                                   // count
        int idLen = intBe(bytes, pos);
        pos += 4;
        String id = new String(bytes, pos, idLen, StandardCharsets.UTF_8);
        pos += idLen;
        int dataLen = intBe(bytes, pos);
        pos += 4;
        String json = new String(bytes, pos, dataLen, StandardCharsets.UTF_8);
        pos += dataLen;

        assertThat(id).isEqualTo("only-id");
        assertThat(json).isEqualTo("{}"); // no _id in the JSON payload
        assertThat(pos).isEqualTo(bytes.length); // exact layout, no trailing bytes
    }

    @Test
    void deserialize_missingOrShortInput_returnsEmpty() {
        assertThat(MdbCollectionSerializer.deserialize(null)).isEmpty();
        assertThat(MdbCollectionSerializer.deserialize(new byte[3])).isEmpty();
    }

    private static int intBe(byte[] b, int pos) {
        return ((b[pos] & 0xFF) << 24) | ((b[pos + 1] & 0xFF) << 16)
                | ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
    }
}
