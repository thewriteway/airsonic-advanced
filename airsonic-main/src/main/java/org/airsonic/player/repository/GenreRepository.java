package org.airsonic.player.repository;

import org.airsonic.player.domain.Genre;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GenreRepository extends JpaRepository<Genre, String> {

    /** Returns the genres with the most songs first. */
    List<Genre> findAllByOrderBySongCountDescNameAsc(Limit limit);
}
