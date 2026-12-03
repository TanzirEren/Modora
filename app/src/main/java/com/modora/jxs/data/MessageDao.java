package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface MessageDao {
    @Insert long insert(MessageEntity m);
    @Update void update(MessageEntity m);
    @Delete void delete(MessageEntity m);

    @Query("SELECT * FROM messages WHERE sessionId = :sid ORDER BY id")
    List<MessageEntity> bySession(long sid);

    @Query("DELETE FROM messages WHERE sessionId = :sid")
    void deleteBySession(long sid);

    @Query("DELETE FROM messages")
    void deleteAll();

    /** Deletes the message with this id and everything after it. */
    @Query("DELETE FROM messages WHERE sessionId = :sid AND id >= :fromId")
    void deleteFrom(long sid, long fromId);

    /** Deletes everything after this id (the message itself stays). */
    @Query("DELETE FROM messages WHERE sessionId = :sid AND id > :afterId")
    void deleteAfter(long sid, long afterId);

    @Query("SELECT model AS model, COALESCE(SUM(tokensIn), 0) AS tin, COALESCE(SUM(tokensOut), 0) AS tout, "
            + "COUNT(*) AS n FROM messages WHERE role = 'assistant' AND model IS NOT NULL AND model != '' "
            + "GROUP BY model ORDER BY tout DESC")
    List<ModelUsage> usageByModel();

    @Query("SELECT COALESCE(SUM(tokensIn), 0) FROM messages")
    long totalIn();

    @Query("SELECT COALESCE(SUM(tokensOut), 0) FROM messages")
    long totalOut();

    @Query("SELECT COALESCE(SUM(tokensIn), 0) FROM messages WHERE sessionId = :sid")
    long sessionIn(long sid);

    @Query("SELECT COALESCE(SUM(tokensOut), 0) FROM messages WHERE sessionId = :sid")
    long sessionOut(long sid);
}
