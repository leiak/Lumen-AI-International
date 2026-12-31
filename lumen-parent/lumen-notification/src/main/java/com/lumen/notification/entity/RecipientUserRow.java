package com.lumen.notification.entity;

import lombok.Data;

/** 接收方用户投影（sys_user 列子集，4.57）. */
@Data
public class RecipientUserRow {
    private Long userId;
    private String email;
    private String phone;
    private String realName;
}
