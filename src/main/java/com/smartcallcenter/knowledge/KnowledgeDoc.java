package com.smartcallcenter.knowledge;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("knowledge_doc")
public class KnowledgeDoc {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String docKey;
    private String title;
    private Integer version;
    private String contentHash;
    private String status;
    private Boolean esSynced;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDocKey() { return docKey; }
    public void setDocKey(String docKey) { this.docKey = docKey; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Boolean getEsSynced() { return esSynced; }
    public void setEsSynced(Boolean esSynced) { this.esSynced = esSynced; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
