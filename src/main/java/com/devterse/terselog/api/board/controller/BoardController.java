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
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.board.constants.BoardCode.*;

@Slf4j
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
        return ResponseEntity.ok(ResponseDto.of(BOARD_RETRIEVED, list));
    }

    /*게시판 조회*/
    @GetMapping("/{boardId}")
    @Operation(summary = "게시판 조회")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<BoardResponse>> get(@PathVariable Long boardId) {
        BoardResponse boardResponse = boardService.get(boardId);
        return ResponseEntity.ok(ResponseDto.of(BOARD_RETRIEVED, boardResponse));
    }

    /*게시판 등록*/
    @PostMapping
    @Operation(summary = "게시판 등록", description = "ADMIN 전용. 이름이 중복이면 409.")
    public ResponseEntity<ResponseDto<Void>> save(@Valid @RequestBody BoardCreate boardCreate) {
        boardService.save(boardCreate);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(BOARD_CREATED));
    }

    //게시판 수정
    @PutMapping("/{boardId}")
    @Operation(summary = "게시판 수정", description = "ADMIN 전용.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long boardId, @Valid @RequestBody BoardEdit boardEdit) {
        boardService.edit(boardId, boardEdit);
        return ResponseEntity.ok(ResponseDto.of(BOARD_UPDATED));
    }

    //게시판 삭제
    @DeleteMapping("/{boardId}")
    @Operation(summary = "게시판 삭제", description = "ADMIN 전용. 게시글이 있으면 409.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long boardId) {
        boardService.delete(boardId);
        return ResponseEntity.ok(ResponseDto.of(BOARD_DELETED));
    }
}
