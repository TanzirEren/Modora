package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface ProviderDao {
    @Insert long insert(ProviderEntity p);
    @Update void update(ProviderEntity p);
    @Delete void delete(ProviderEntity p);

    @Query("SELECT * FROM providers ORDER BY sortOrder, id")
    List<ProviderEntity> all();

    @Query("SELECT * FROM providers WHERE enabled = 1 ORDER BY sortOrder, id")
    List<ProviderEntity> enabled();

    @Query("SELECT * FROM providers WHERE id = :id")
    ProviderEntity get(long id);
}
