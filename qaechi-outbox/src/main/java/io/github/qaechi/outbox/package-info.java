/**
 * Transactional outbox for qaechi parse jobs, on plain JDBC.
 *
 * <pre>{@code
 * Outbox outbox = Outbox.builder().build();
 * try (Connection c = dataSource.getConnection()) {
 *     c.setAutoCommit(false);
 *     saveContract(c, contract);
 *     String jobId = outbox.request(c, JobRequest.builder(contract.id(), contract.path(), "contract")
 *             .field("party", FieldSpec.TEXT)
 *             .build());
 *     saveJobId(c, contract.id(), jobId);
 *     c.commit();   // the contract and the parse request exist together, or neither does
 * }
 * }</pre>
 *
 * <p>The row is a {@link io.github.qaechi.contracts.JobMessage} in the columns Debezium's outbox
 * EventRouter reads: a relay sends it to Kafka after the commit, and a parser worker runs it.
 * Delivery is at least once; the worker skips a job ID it has already finished.
 */
package io.github.qaechi.outbox;
