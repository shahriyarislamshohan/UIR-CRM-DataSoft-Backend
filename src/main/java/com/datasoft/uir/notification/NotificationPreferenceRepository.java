package com.datasoft.uir.notification;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, NotificationPreference.Id> {
}
