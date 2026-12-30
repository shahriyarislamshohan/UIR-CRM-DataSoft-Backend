package com.datasoft.uir.file;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Files (11.2). Built in phase 4. */
@RestController
@RequestMapping("/api/v1")
public class FileController {

    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    FileView uploadFile(@RequestPart MultipartFile file) {
        throw notBuiltYet();
    }

    @GetMapping("/files/{id}")
    ResponseEntity<Resource> downloadFile(@PathVariable long id) {
        throw notBuiltYet();
    }
}
