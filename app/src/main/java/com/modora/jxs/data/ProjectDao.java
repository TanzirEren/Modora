package com.modora.jxs.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface ProjectDao {
    @Insert long insert(ProjectEntity p);
    @Update void update(ProjectEntity p);
    @Delete void delete(ProjectEntity p);

    @Query("SELECT * FROM projects ORDER BY name COLLATE NOCASE")
    List<ProjectEntity> all();
}
