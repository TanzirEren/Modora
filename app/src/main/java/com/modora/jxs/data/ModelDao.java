package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface ModelDao {
    @Insert List<Long> insertAll(List<ModelEntity> models);
    @Update void update(ModelEntity m);

    @Query("SELECT * FROM models WHERE providerId = :pid ORDER BY free DESC, modelId")
    List<ModelEntity> byProvider(long pid);

    @Query("DELETE FROM models WHERE providerId = :pid")
    void deleteByProvider(long pid);

    @Query("SELECT * FROM models WHERE enabled = 1 AND providerId IN "
            + "(SELECT id FROM providers WHERE enabled = 1) ORDER BY free DESC, modelId")
    List<ModelEntity> enabledModels();

    @Query("SELECT COUNT(*) FROM models WHERE providerId = :pid AND enabled = 1")
    int countEnabled(long pid);
}
