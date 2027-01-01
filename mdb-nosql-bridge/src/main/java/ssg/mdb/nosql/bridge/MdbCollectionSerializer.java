package ssg.mdb.nosql.bridge;

import ssg.pex.nosql.Document;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Serializes/deserializes a NoSQL collection's documents to/from a raw byte array
 * suitable for storage in an MDB fragment.
 *
 * <p>Binary layout (big-endian — the {@link ByteBuffer} default):
 * <pre>
 * [4 bytes] count of documents
 * for each document:
 *   [4 bytes] _id string length (UTF-8)
 *   [n bytes] _id string (UTF-8)
 *   [4 bytes] JSON data length (UTF-8)
 *   [n bytes] JSON of all fields except _id (UTF-8)
 * </pre>
 */
public final class MdbCollectionSerializer {

    private MdbCollectionSerializer() {}

    /**
     * Serializes a list of documents to bytes.
     *
     * @param docs documents to serialize (each must have a non-null {@code _id})
     * @return byte array in the format described above
     */
    public static byte[] serialize(List<Document> docs) {
        // First pass: encode all documents to byte arrays
        List<byte[]> idBytes = new ArrayList<>(docs.size());
        List<byte[]> dataBytes = new ArrayList<>(docs.size());

        for (Document doc : docs) {
            Object id = doc.get(Document.ID_FIELD);
            String idStr = (id != null) ? id.toString() : "";
            idBytes.add(idStr.getBytes(StandardCharsets.UTF_8));

            // Build a map of all fields except _id
            Document rest = new Document();
            for (Map.Entry<String, Object> entry : doc.entrySet()) {
                if (!Document.ID_FIELD.equals(entry.getKey())) {
                    rest.put(entry.getKey(), entry.getValue());
                }
            }
            String json = SimpleJson.toJson(rest);
            dataBytes.add(json.getBytes(StandardCharsets.UTF_8));
        }

        // Compute total size
        int size = 4; // count
        for (int i = 0; i < docs.size(); i++) {
            size += 4 + idBytes.get(i).length;  // id
            size += 4 + dataBytes.get(i).length; // data
        }

        ByteBuffer buf = ByteBuffer.allocate(size);
        buf.putInt(docs.size());
        for (int i = 0; i < docs.size(); i++) {
            byte[] id = idBytes.get(i);
            byte[] data = dataBytes.get(i);
            buf.putInt(id.length);
            buf.put(id);
            buf.putInt(data.length);
            buf.put(data);
        }

        return buf.array();
    }

    /**
     * Deserializes bytes produced by {@link #serialize(List)} back into documents.
     *
     * @param data byte array in the serialized format
     * @return list of documents with {@code _id} restored
     */
    @SuppressWarnings("unchecked")
    public static List<Document> deserialize(byte[] data) {
        if (data == null || data.length < 4) {
            return new ArrayList<>();
        }

        ByteBuffer buf = ByteBuffer.wrap(data);
        int count = buf.getInt();
        List<Document> docs = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            int idLen = buf.getInt();
            byte[] idRaw = new byte[idLen];
            buf.get(idRaw);
            String idStr = new String(idRaw, StandardCharsets.UTF_8);

            int dataLen = buf.getInt();
            byte[] dataRaw = new byte[dataLen];
            buf.get(dataRaw);
            String json = new String(dataRaw, StandardCharsets.UTF_8);

            Document doc = new Document();
            doc.put(Document.ID_FIELD, idStr);

            // Parse JSON of remaining fields and merge into doc
            Object parsed = SimpleJson.fromJson(json);
            if (parsed instanceof java.util.Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    doc.put(entry.getKey().toString(), entry.getValue());
                }
            }

            docs.add(doc);
        }

        return docs;
    }
}
