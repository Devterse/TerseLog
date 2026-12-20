package com.devterse.terselog.api.board.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.devterse.terselog.api.board.dto.request.BoardCreate;
import com.devterse.terselog.api.board.dto.request.BoardEdit;
import com.devterse.terselog.api.board.dto.response.BoardResponse;
import com.devterse.terselog.api.board.service.BoardService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.board.constants.BoardCode.*;

@Tag(name = "게시판", description = "게시판 조회는 공개, 등록·수정·삭제는 ADMIN")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/boards")
public class BoardController {

    private final BoardService boardService;

    @GetMapping
    @Operation(summary = "게시판 목록")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<List<BoardResponse>>> getList() {
        List<BoardResponse> list = boardService.findAll();
        return ResponseDto.of(BOARD_RETRIEVED, list).toResponseEntity();
    }

    //게시판 조회
    @GetMapping("/{boardId}")
    @Operation(summary = "게시판 조회")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<BoardResponse>> get(@PathVariable Long boardId) {
        BoardResponse boardResponse = boardService.get(boardId);
        return ResponseDto.of(BOARD_RETRIEVED, boardResponse).toResponseEntity();
    }

    //게시판 등록
    @PostMapping
    @Operation(summary = "게시판 등록", description = "ADMIN 전용. 이름이 중복이면 409. data는 새 게시판 id.")
    public ResponseEntity<ResponseDto<Long>> save(@Valid @RequestBody BoardCreate boardCreate) {
        Long boardId = boardService.save(boardCreate);
        return ResponseDto.of(BOARD_CREATED, boardId).toResponseEntity();
    }

    //게시판 수정
    @PutMapping("/{boardId}")
    @Operation(summary = "게시판 수정", description = "ADMIN 전용.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long boardId, @Valid @RequestBody BoardEdit boardEdit) {
        boardService.edit(boardId, boardEdit);
        return ResponseDto.of(BOARD_UPDATED).toResponseEntity();
    }

    //게시판 삭제
    @DeleteMapping("/{boardId}")
    @Operation(summary = "게시판 삭제", description = "ADMIN 전용. 게시글이 있으면 409.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long boardId) {
        boardService.delete(boardId);
        return ResponseDto.of(BOARD_DELETED).toResponseEntity();
    }
}
