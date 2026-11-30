package com.huynqb.laundrylocker.assistant.knowledge;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/// Đoạn đã nhúng + tìm kiếm vector (pgvector, khoảng cách cosine `<=>`).
@Repository
public class ChunkRepository {

    private final JdbcTemplate jdbc;

    public ChunkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /// Thay toàn bộ đoạn của tài liệu (đánh chỉ mục lại cũng đi đường này).
    public void replace(long documentId, List<TextChunker.Chunk> chunks, List<float[]> embeddings) {
        if (chunks.size() != embeddings.size()) {
            throw new IllegalArgumentException("chunks and embeddings differ in size");
        }
        jdbc.update("DELETE FROM kb_chunks WHERE document_id = ?", documentId);
        List<Object[]> rows = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            TextChunker.Chunk chunk = chunks.get(i);
            String heading = chunk.heading() == null || chunk.heading().length() <= 500
                    ? chunk.heading()
                    : chunk.heading().substring(0, 500);
            rows.add(new Object[] {documentId, i, heading, chunk.content(), vectorLiteral(embeddings.get(i))});
        }
        jdbc.batchUpdate(
                "INSERT INTO kb_chunks (document_id, ordinal, heading, content, embedding) "
                        + "VALUES (?, ?, ?, ?, CAST(? AS vector))",
                rows);
    }

    /// Các đoạn của một tài liệu theo thứ tự trong tài liệu (admin xem trợ lý đọc được gì).
    public List<KnowledgeChunk> findByDocument(long documentId) {
        return jdbc.query(
                "SELECT id, ordinal, heading, content FROM kb_chunks WHERE document_id = ? ORDER BY ordinal",
                (rs, i) -> new KnowledgeChunk(
                        rs.getLong("id"), rs.getInt("ordinal"), rs.getString("heading"), rs.getString("content")),
                documentId);
    }

    /// Top `limit` đoạn gần câu hỏi nhất trong các tài liệu người hỏi được đọc. Không lọc theo
    /// trạng thái: đoạn chỉ tồn tại khi đã đánh chỉ mục xong, và đánh chỉ mục lại thay đoạn trong một
    /// transaction ⇒ tài liệu đang (hoặc lỗi khi) đánh chỉ mục lại vẫn trả lời bằng đoạn cũ.
    /// `readerRoles` null ⇒ không lọc (ADMIN).
    ///
    /// Lọc vai trò TRƯỚC rồi so khoảng cách chính xác trên phần được đọc (CTE MATERIALIZED). Để chỉ mục HNSW chạy
    /// trước thì nó chỉ trả ~40 đoạn gần nhất rồi mới lọc: kho nhiều tài liệu nội bộ là khách mất kết quả dù có
    /// tài liệu đúng. Kho vài nghìn đoạn thì quét chính xác chỉ tốn vài mili giây.
    public List<RetrievedChunk> search(float[] query, List<String> readerRoles, int limit) {
        List<Object> args = new ArrayList<>();
        args.add(vectorLiteral(query));
        StringBuilder sql = new StringBuilder(
                "WITH readable AS MATERIALIZED ("
                        + "SELECT c.id, c.document_id, d.title, c.ordinal, c.heading, c.content, "
                        + "c.embedding <=> CAST(? AS vector) AS distance "
                        + "FROM kb_chunks c JOIN kb_documents d ON d.id = c.document_id");
        if (readerRoles != null) {
            sql.append(" WHERE d.allowed_roles && CAST(? AS text[])");
            args.add(RoleSet.toArrayLiteral(readerRoles));
        }
        sql.append(") SELECT id, document_id, title, ordinal, heading, content, 1 - distance AS score "
                + "FROM readable ORDER BY distance, id LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), (rs, i) -> new RetrievedChunk(
                rs.getLong("id"),
                rs.getLong("document_id"),
                rs.getString("title"),
                rs.getInt("ordinal"),
                rs.getString("heading"),
                rs.getString("content"),
                rs.getDouble("score")), args.toArray());
    }

    static String vectorLiteral(float[] vector) {
        StringBuilder out = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            float value = vector[i];
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new IllegalArgumentException("Embedding contains a non-finite value");
            }
            out.append(value);
        }
        return out.append(']').toString();
    }
}
