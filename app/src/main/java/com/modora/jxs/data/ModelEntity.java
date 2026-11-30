package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "models", indices = {@Index("providerId")})
public class ModelEntity {
    @PrimaryKey(autoGenerate = true) public long id;
    public long providerId;
    public String modelId;
    public int free;
    public int enabled;
}
