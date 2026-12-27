package com.devops.store.listing;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The filters themselves are tested against real MySQL in MarketplaceFlowIT. */
@ExtendWith(MockitoExtension.class)
class ListingSearchServiceTest {

    @Mock
    private ListingRepository listingRepository;
    @Mock
    private PhotoStorage photoStorage;
    @InjectMocks
    private ListingSearchService service;

    @Test
    void publicResponseHasNoImeiField() {
        assertThat(Arrays.stream(ListingDtos.PublicListingResponse.class.getRecordComponents())
                .map(RecordComponent::getName)).noneMatch(name -> name.toLowerCase().contains("imei"));
    }

    @Test
    void requestFillsInDefaultsAndTrims() {
        var request = new ListingDtos.ListingSearchRequest(
                " s23 ", null, null, null, null, null, null, null, null, null);

        assertThat(request.q()).isEqualTo("s23");
        assertThat(request.sort()).isEqualTo("newest");
        assertThat(request.page()).isZero();
        assertThat(request.size()).isEqualTo(12);
    }

    @Test
    void everySortEndsWithTheIdAndUnknownOnesAreRejected() {
        for (String sort : new String[] {"newest", "price_asc", "price_desc"}) {
            assertThat(ListingSearchService.resolveSort(sort).stream().map(Sort.Order::getProperty).toList())
                    .hasSize(2).last().isEqualTo("id");
        }
        assertThatThrownBy(() -> ListingSearchService.resolveSort("imei")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void searchTextIsMatchedLiterally() {
        assertThat(ListingSearchService.containsPattern("100%_new!")).isEqualTo("%100!%!_new!!%");
    }

    @Test
    void rejectsAnUpsideDownPriceRange() {
        var request = new ListingDtos.ListingSearchRequest(null, null, null, null,
                new BigDecimal("200"), new BigDecimal("100"), null, null, null, null);

        assertThatThrownBy(() -> service.search(request)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(listingRepository);
    }

    @Test
    void hiddenListingIsNotFound() {
        when(listingRepository.findPublic(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(9L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getPhoto(9L, 1L)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(photoStorage);
    }
}
