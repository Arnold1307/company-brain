package dev.openbrain.proposals.adapter.out;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.domain.Proposal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Objects;

@Repository
public class ProposalJdbcRepository implements ProposalRepository {
    private final JdbcTemplate jdbc;
    public ProposalJdbcRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public Proposal save(UserId author, String path, String branch, CommitSha base, CommitSha commit, String origin) {
        Long id = jdbc.queryForObject("""
                insert into proposal (author_id, path, branch, base_commit, proposal_commit, origin)
                values (?, ?, ?, ?, ?, ?) returning id
                """, Long.class, author.value(), path, branch, base.value(), commit.value(), origin);
        return new Proposal(Objects.requireNonNull(id), author, path, branch, base, commit, origin);
    }
}
