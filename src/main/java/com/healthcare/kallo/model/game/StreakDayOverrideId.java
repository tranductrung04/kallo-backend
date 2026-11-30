package com.healthcare.kallo.model.game;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StreakDayOverrideId implements Serializable {
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "local_date", nullable = false)
  private LocalDate localDate;

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof StreakDayOverrideId that)) return false;
    return Objects.equals(userId, that.userId) && Objects.equals(localDate, that.localDate);
  }

  @Override
  public int hashCode() {
    return Objects.hash(userId, localDate);
  }
}
