package com.example.travelvideo.repository;

import com.example.travelvideo.entity.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProjectRepository extends JpaRepository<Project, Long> {

    List<Project> findAllByOrderByIdAsc();

    @Query("select coalesce(max(p.serialNo), 0) from Project p")
    Integer findMaxSerialNo();
}
