package com.devops.store.seller;

import java.time.Instant;
import java.util.List;

import com.devops.store.common.GlobalExceptionHandler;
import com.devops.store.common.PagedResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SellerControllersTest {

    private static final String EMAIL = "nimali@devopsstore.local";
    private static final String ADMIN = "admin@devopsstore.local";

    @Mock
    private SellerService sellerService;

    @Test
    void sellerCanReadAndSubmitTheirOwnProfile() throws Exception {
        MockMvc mockMvc = mvc(new SellerController(sellerService));
        when(sellerService.getOwnProfile(EMAIL)).thenReturn(profile(SellerStatus.PENDING));
        when(sellerService.apply(EMAIL, new SellerDtos.SellerApplicationRequest(
                "Nimali Mobiles", District.GALLE, "0700000000", "Used phones"))).thenReturn(profile(SellerStatus.PENDING));

        mockMvc.perform(get("/api/v1/seller/profile").principal(login(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        mockMvc.perform(post("/api/v1/seller/profile").principal(login(EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"  Nimali Mobiles ","district":"GALLE",
                                 "phone":"0700000000","bio":" Used phones "}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3));
    }

    @Test
    void invalidApplicationsNeverReachTheService() throws Exception {
        MockMvc mockMvc = mvc(new SellerController(sellerService));

        mockMvc.perform(post("/api/v1/seller/profile").principal(login(EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\" a \",\"phone\":\"+94 70\",\"bio\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.displayName").exists())
                .andExpect(jsonPath("$.fieldErrors.district").exists())
                .andExpect(jsonPath("$.fieldErrors.phone").exists())
                .andExpect(jsonPath("$.fieldErrors.bio").exists());
        mockMvc.perform(post("/api/v1/seller/profile").principal(login(EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Nimali Mobiles","district":"ATLANTIS",
                                 "phone":"0700000000","bio":"Used phones"}"""))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(sellerService);
    }

    @Test
    void adminCanListApproveAndReject() throws Exception {
        MockMvc mockMvc = mvc(new AdminSellerController(sellerService));
        when(sellerService.listForReview(SellerStatus.PENDING, 0, 20)).thenReturn(new PagedResponse<>(
                List.of(review(SellerStatus.PENDING)), 0, 20, 1, 1, false, false, "submitted_at_asc"));
        when(sellerService.approve(3L, ADMIN)).thenReturn(review(SellerStatus.APPROVED));
        when(sellerService.reject(3L, ADMIN, "Unclear")).thenReturn(review(SellerStatus.REJECTED));

        mockMvc.perform(get("/api/v1/admin/sellers").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].applicantEmail").value(EMAIL));
        mockMvc.perform(post("/api/v1/admin/sellers/3/approve").principal(login(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.status").value("APPROVED"));
        mockMvc.perform(post("/api/v1/admin/sellers/3/reject").principal(login(ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\" Unclear \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.status").value("REJECTED"));
        mockMvc.perform(post("/api/v1/admin/sellers/3/reject").principal(login(ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    private MockMvc mvc(Object controller) {
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private UsernamePasswordAuthenticationToken login(String email) {
        return new UsernamePasswordAuthenticationToken(email, null);
    }

    private SellerDtos.SellerProfileResponse profile(SellerStatus status) {
        return new SellerDtos.SellerProfileResponse(3L, "Nimali Mobiles", District.GALLE, "0700000000",
                "Used phones", status, null, Instant.EPOCH, null);
    }

    private SellerDtos.SellerReviewResponse review(SellerStatus status) {
        return new SellerDtos.SellerReviewResponse("Nimali Perera", EMAIL, profile(status));
    }
}
