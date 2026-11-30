package com.example.psp_backend.controller;

import com.example.psp_backend.dto.UserDTO;
import com.example.psp_backend.model.UserAccount;
import com.example.psp_backend.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
@CrossOrigin
public class UserController {

    @Autowired
    private AuthenticationManager authenticationManager;

    @Autowired
    private UserService userService;

    //@PreAuthorize("isAuthenticated()")
    //@GetMapping("/user/{userId}")
    //public UserAccount loadById(@PathVariable Long userId) {
     //   return this.userService.findById(userId);
   // }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/whoami")
    public UserDTO user(Principal user) {
        return this.userService.getUser(user.getName());
    }
}

