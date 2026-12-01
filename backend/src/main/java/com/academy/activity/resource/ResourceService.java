package com.academy.activity.resource;

import java.util.List;

import com.academy.activity.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResourceService {

    private final ResourceRepository repository;

    public ResourceService(ResourceRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<ResourceResponse> list() {
        return repository.findAll().stream().map(ResourceResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public ResourceItem requireVenue(String id) {
        ResourceItem item = repository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Venue not found: " + id));
        if (item.getResourceType() != ResourceType.VENUE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "NOT_A_VENUE", id + " is not a venue");
        }
        return item;
    }

    @Transactional
    public ResourceItem lockVenue(String id) {
        ResourceItem item = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Venue not found: " + id));
        if (item.getResourceType() != ResourceType.VENUE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "NOT_A_VENUE", id + " is not a venue");
        }
        if (item.getStatus() != ResourceStatus.AVAILABLE) {
            throw new BusinessException(
                    HttpStatus.CONFLICT, "RESOURCE_UNAVAILABLE", "Venue is not available: " + id);
        }
        return item;
    }
}

