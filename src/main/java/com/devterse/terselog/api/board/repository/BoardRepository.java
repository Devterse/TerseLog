package com.devterse.terselog.api.board.repository;

import com.devterse.terselog.api.board.entity.Board;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BoardRepository extends JpaRepository<Board, Long> {

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long boardId);
}
