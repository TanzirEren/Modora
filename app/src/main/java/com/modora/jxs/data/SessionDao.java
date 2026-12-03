package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface SessionDao {
    @Insert long insert(SessionEntity s);
    @Update void update(SessionEntity s);
    @Delete void delete(SessionEntity s);

    @Query("SELECT * FROM sessions ORDER BY pinned DESC, updatedAt DESC")
    List<SessionEntity> all();

    @Query("SELECT * FROM sessions WHERE id = :id")
    SessionEntity get(long id);

    @Query("SELECT DISTINCT s.* FROM sessions s LEFT JOIN messages m ON m.sessionId = s.id "
            + "WHERE s.title LIKE '%' || :q || '%' OR m.content LIKE '%' || :q || '%' "
            + "ORDER BY s.pinned DESC, s.updatedAt DESC")
    List<SessionEntity> search(String q);

    @Query("UPDATE sessions SET projectId = :pid WHERE id = :id")
    void move(long id, long pid);

    @Query("UPDATE sessions SET projectId = 0 WHERE projectId = :pid")
    void clearProject(long pid);

    @Query("DELETE FROM sessions")
    void deleteAll();

    @Query("UPDATE sessions SET updatedAt = :t WHERE id = :id")
    void touch(long id, long t);
}
