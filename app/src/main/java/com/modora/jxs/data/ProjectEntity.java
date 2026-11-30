package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "projects")
public class ProjectEntity {
    @PrimaryKey(autoGenerate = true) public long id;
    public String name;
    public long createdAt;
}
