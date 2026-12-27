package com.manga.mapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface StyleEditionMapper {
    String latest(long projectId);
    List<String> history(long projectId);
    void insert(long projectId, int version, String document);
    void confirm(long projectId, int version, String document);
}
