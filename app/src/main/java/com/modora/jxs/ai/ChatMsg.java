package com.modora.jxs.ai;

import java.util.ArrayList;
import java.util.List;

public class ChatMsg {
    public String role;
    public String content;
    public List<AttachUtil.Att> atts = new ArrayList<>();

    public ChatMsg(String role, String content) {
        this.role = role;
        this.content = content;
    }
}
