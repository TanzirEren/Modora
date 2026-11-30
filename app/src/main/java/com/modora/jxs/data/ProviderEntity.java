package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "providers")
public class ProviderEntity {
    public static final String T_OPENAI = "openai";
    public static final String T_ANTHROPIC = "anthropic";

    @PrimaryKey(autoGenerate = true) public long id;
    public String name;
    public String baseUrl;
    public String type;
    /** AES-GCM encrypted JSON array of API keys (Android Keystore). */
    public String keysEnc;
    public int enabled;
    public int sortOrder;
}
