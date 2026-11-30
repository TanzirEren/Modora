package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface PromptDao {
    @Insert long insert(PromptEntity p);
    @Delete void delete(PromptEntity p);

    @Query("SELECT * FROM prompts ORDER BY createdAt DESC")
    List<PromptEntity> all();
}
