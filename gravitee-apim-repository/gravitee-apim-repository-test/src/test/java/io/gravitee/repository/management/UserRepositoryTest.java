/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.repository.management;

import static io.gravitee.repository.utils.DateUtils.compareDate;
import static java.util.Arrays.asList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import org.junit.Assert;
import org.junit.Test;

public class UserRepositoryTest extends AbstractManagementRepositoryTest {

    @Override
    protected String getTestCasesPath() {
        return "/data/user-tests/";
    }

    @Test
    public void createUserTest() throws Exception {
        String username = "createuser1";

        User user = new User();
        user.setId("createuser1");
        user.setOrganizationId("DEFAULT");
        user.setCreatedAt(new Date());
        user.setUpdatedAt(user.getCreatedAt());
        user.setEmail(String.format("%s@gravitee.io", username));
        user.setStatus(UserStatus.ACTIVE);
        user.setSource("gravitee");
        user.setSourceId("createuser1");
        user.setLoginCount(123);
        user.setFirstConnectionAt(new Date(1439052010883L));
        user.setNewsletterSubscribed(false);
        User userCreated = userRepository.create(user);

        assertNotNull("User created is null", userCreated);

        Optional<User> optional = userRepository.findBySource("gravitee", "createuser1", "DEFAULT");

        assertTrue("Unable to find saved user", optional.isPresent());
        User userFound = optional.get();

        assertEquals("Invalid saved organization id.", user.getOrganizationId(), userFound.getOrganizationId());
        assertEquals("Invalid saved user name.", user.getId(), userFound.getId());
        assertEquals("Invalid saved user mail.", user.getEmail(), userFound.getEmail());
        assertEquals("Invalid saved user status.", user.getStatus(), userFound.getStatus());
        assertEquals("Invalid saved user login count.", user.getLoginCount(), userFound.getLoginCount());
        assertEquals("Invalid saved user first connection at.", user.getFirstConnectionAt(), userFound.getFirstConnectionAt());
        assertEquals("Invalid saved user newsletter.", user.getNewsletterSubscribed(), false);
    }

    @Test
    public void should_suspend_a_user_and_cut_off_its_sessions() throws Exception {
        createActiveUser("user-suspended");
        final Date cutOff = new Date(1_700_000_000_000L);

        final User suspended = userRepository.updateAccess("user-suspended", UserStatus.SUSPENDED, cutOff, cutOff).orElseThrow();

        assertEquals(UserStatus.SUSPENDED, suspended.getStatus());
        assertEquals(cutOff.getTime(), suspended.getSessionsValidAfter().getTime());
        assertEquals(cutOff.getTime(), suspended.getUpdatedAt().getTime());
        assertEquals(3, suspended.getLoginCount());
        assertEquals("user-suspended@gravitee.io", suspended.getEmail());
    }

    @Test
    public void should_reactivate_a_user_and_keep_its_sessions_cut_off() throws Exception {
        createActiveUser("user-reactivated");
        final Date cutOff = new Date(1_700_000_000_000L);
        userRepository.updateAccess("user-reactivated", UserStatus.SUSPENDED, cutOff, cutOff);

        final User reactivated = userRepository.updateAccess("user-reactivated", UserStatus.ACTIVE, null, new Date()).orElseThrow();

        assertEquals(UserStatus.ACTIVE, reactivated.getStatus());
        assertEquals(cutOff.getTime(), reactivated.getSessionsValidAfter().getTime());
    }

    @Test
    public void should_not_change_the_access_of_an_unknown_user() throws Exception {
        assertTrue(userRepository.updateAccess("unknown-user", UserStatus.SUSPENDED, new Date(), new Date()).isEmpty());
    }

    @Test
    public void should_not_undo_a_suspension_with_an_older_copy_of_the_user() throws Exception {
        createActiveUser("user-suspended-while-connecting");
        final User olderCopy = userRepository.findById("user-suspended-while-connecting").orElseThrow();
        final Date cutOff = new Date(1_700_000_000_000L);
        userRepository.updateAccess("user-suspended-while-connecting", UserStatus.SUSPENDED, cutOff, cutOff);

        olderCopy.setLoginCount(olderCopy.getLoginCount() + 1);
        olderCopy.setSessionsValidAfter(null);
        userRepository.update(olderCopy);

        final User user = userRepository.findById("user-suspended-while-connecting").orElseThrow();
        assertEquals(UserStatus.SUSPENDED, user.getStatus());
        assertEquals(cutOff.getTime(), user.getSessionsValidAfter().getTime());
        assertEquals(4, user.getLoginCount());
    }

    @Test
    public void should_archive_a_suspended_user() throws Exception {
        createActiveUser("user-suspended-then-archived");
        final Date cutOff = new Date(1_700_000_000_000L);
        final User suspended = userRepository
            .updateAccess("user-suspended-then-archived", UserStatus.SUSPENDED, cutOff, cutOff)
            .orElseThrow();

        suspended.setStatus(UserStatus.ARCHIVED);
        userRepository.update(suspended);

        final User user = userRepository.findById("user-suspended-then-archived").orElseThrow();
        assertEquals(UserStatus.ARCHIVED, user.getStatus());
        assertEquals(cutOff.getTime(), user.getSessionsValidAfter().getTime());
    }

    @Test
    public void should_not_undo_a_reactivation_with_an_older_copy_of_the_user() throws Exception {
        createActiveUser("user-reactivated-while-updated");
        final Date suspendedAt = new Date(1_700_000_000_000L);
        final Date reactivatedAt = new Date(1_700_000_100_000L);
        final User olderCopy = userRepository
            .updateAccess("user-reactivated-while-updated", UserStatus.SUSPENDED, suspendedAt, suspendedAt)
            .orElseThrow();
        userRepository.updateAccess("user-reactivated-while-updated", UserStatus.ACTIVE, reactivatedAt, reactivatedAt);

        olderCopy.setLoginCount(olderCopy.getLoginCount() + 1);
        userRepository.update(olderCopy);

        final User user = userRepository.findById("user-reactivated-while-updated").orElseThrow();
        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertEquals(reactivatedAt.getTime(), user.getSessionsValidAfter().getTime());
        assertEquals(4, user.getLoginCount());
    }

    @Test
    public void should_not_change_the_access_of_an_archived_user() throws Exception {
        createActiveUser("user-archived-while-suspended");
        final User archived = userRepository.findById("user-archived-while-suspended").orElseThrow();
        archived.setStatus(UserStatus.ARCHIVED);
        userRepository.update(archived);

        assertTrue(userRepository.updateAccess("user-archived-while-suspended", UserStatus.SUSPENDED, new Date(), new Date()).isEmpty());

        final User user = userRepository.findById("user-archived-while-suspended").orElseThrow();
        assertEquals(UserStatus.ARCHIVED, user.getStatus());
        assertNull(user.getSessionsValidAfter());
    }

    private void createActiveUser(String id) throws TechnicalException {
        User user = new User();
        user.setId(id);
        user.setOrganizationId("DEFAULT");
        user.setCreatedAt(new Date());
        user.setUpdatedAt(user.getCreatedAt());
        user.setEmail(id + "@gravitee.io");
        user.setStatus(UserStatus.ACTIVE);
        user.setSource("gravitee");
        user.setSourceId(id);
        user.setLoginCount(3);
        userRepository.create(user);
    }

    @Test
    public void shouldUpdate() throws Exception {
        Optional<User> optional = userRepository.findById("id2update");
        assertTrue("userRepository to update not found", optional.isPresent());

        final User user = optional.get();
        user.setSource("sourceUpdated");
        user.setOrganizationId("new_DEFAULT");
        user.setSourceId("sourceIdUpdated");
        user.setPassword("passwordUpdated");
        user.setEmail("emailUpdated");
        user.setFirstname("firstnameUpdated");
        user.setLastname("lastnameUpdated");
        user.setPicture("pictureUpdated");
        user.setStatus(UserStatus.ARCHIVED);
        user.setCreatedAt(new Date(1439032010883L));
        user.setUpdatedAt(new Date(1439042010883L));
        user.setLastConnectionAt(new Date(1439052010883L));
        user.setLoginCount(123);
        user.setNewsletterSubscribed(true);
        user.setFirstConnectionAt(new Date(1439052010883L));

        long nbUsersBeforeUpdate = userRepository
            .search(null, new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build())
            .getTotalElements();
        userRepository.update(user);
        long nbUsersAfterUpdate = userRepository
            .search(null, new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build())
            .getTotalElements();

        assertEquals(nbUsersBeforeUpdate, nbUsersAfterUpdate);

        Optional<User> optionalUpdated = userRepository.findById("id2update");
        assertTrue("User to update not found", optionalUpdated.isPresent());

        final User userUpdated = optionalUpdated.get();
        assertEquals("Invalid saved organization id.", "new_DEFAULT", userUpdated.getOrganizationId());
        assertEquals("Invalid saved source", "sourceUpdated", userUpdated.getSource());
        assertEquals("Invalid saved sourceId", "sourceIdUpdated", userUpdated.getSourceId());
        assertEquals("Invalid saved password", "passwordUpdated", userUpdated.getPassword());
        assertEquals("Invalid saved email", "emailUpdated", userUpdated.getEmail());
        assertEquals("Invalid saved firstname", "firstnameUpdated", userUpdated.getFirstname());
        assertEquals("Invalid saved lastname", "lastnameUpdated", userUpdated.getLastname());
        assertEquals("Invalid saved picture", "pictureUpdated", userUpdated.getPicture());
        assertTrue("Invalid saved createDate", compareDate(new Date(1439032010883L), userUpdated.getCreatedAt()));
        assertTrue("Invalid saved updateDate", compareDate(new Date(1439042010883L), userUpdated.getUpdatedAt()));
        assertTrue("Invalid saved lastConnection", compareDate(new Date(1439052010883L), userUpdated.getLastConnectionAt()));
        assertEquals("Invalid status", UserStatus.ARCHIVED, userUpdated.getStatus());
        assertEquals("Invalid saved user login count.", 123, userUpdated.getLoginCount());
        assertEquals("Invalid saved user newsletter subscribed", true, userUpdated.getNewsletterSubscribed());
        assertEquals("Invalid saved user first connection at.", user.getFirstConnectionAt(), userUpdated.getFirstConnectionAt());
    }

    @Test
    public void shouldSearchAllWithEnvironment() throws Exception {
        List<User> users = userRepository
            .search(
                new UserCriteria.Builder().organizationId("DEFAULT").build(),
                new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build()
            )
            .getContent();

        assertNotNull(users);
        assertEquals("Invalid user numbers in search", 1, users.size());
        assertEquals("user0", users.getFirst().getId());
    }

    @Test
    public void shouldSearchAllWithNullCriteria() throws Exception {
        List<User> users = userRepository
            .search(null, new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build())
            .getContent();

        assertNotNull(users);
        assertEquals("Invalid user numbers in search", 11, users.size());
        assertEquals("id2update", users.get(0).getId());
        assertEquals("idSpecialChar", users.get(1).getId());
        assertEquals("user0", users.get(2).getId());
        assertEquals("user1", users.get(3).getId());
        assertEquals("user2", users.get(4).getId());
        assertEquals("user2delete", users.get(5).getId());
        assertEquals("user3", users.get(6).getId());
        assertEquals("user3delete", users.get(7).getId());
        assertEquals("user4", users.get(8).getId());
        assertEquals("user4delete", users.get(9).getId());
        assertEquals("user5", users.get(10).getId());
    }

    @Test
    public void shouldSearchAllWithEmptyCriteria() throws Exception {
        List<User> users = userRepository
            .search(new UserCriteria.Builder().build(), new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build())
            .getContent();
    }

    @Test
    public void shouldSearchArchivedUsers() throws Exception {
        List<User> users = userRepository
            .search(
                new UserCriteria.Builder().statuses(UserStatus.ARCHIVED).build(),
                new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build()
            )
            .getContent();

        Assert.assertNotNull(users);
        assertEquals("Invalid user numbers in find archived", 1, users.size());
    }

    @Test
    public void findUserBySourceCaseInsensitive() throws Exception {
        Optional<User> user1 = userRepository.findBySource("gravitee", "user1", "DEV");
        Optional<User> user1Upper = userRepository.findBySource("gravitee", "USER1", "DEV");
        assertTrue(user1.isPresent());
        assertTrue(user1Upper.isPresent());
        assertEquals(user1.get().getId(), user1Upper.get().getId());
    }

    @Test
    public void findUserByEmail() throws Exception {
        List<User> user1 = userRepository.findByEmail("user0@gravitee.io", "DEFAULT");
        List<User> user1Upper = userRepository.findByEmail("usER0@gravitee.io", "DEFAULT");
        assertFalse(user1.isEmpty());
        assertFalse(user1Upper.isEmpty());
        assertEquals(user1.getFirst().getId(), user1Upper.getFirst().getId());
    }

    @Test
    public void findUserBySourceSpecialCharacters() throws Exception {
        Optional<User> user = userRepository.findBySource("sourceSpecialChar", "sourceIdSpecialChar+test@me [IT] & others", "DEV");
        assertTrue(user.isPresent());
    }

    @Test
    public void shouldSearchUsersWithNoStatus() throws Exception {
        List<User> users = userRepository
            .search(new UserCriteria.Builder().noStatus().build(), new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build())
            .getContent();

        Assert.assertNotNull(users);
        assertEquals("Invalid user numbers in find no status", 1, users.size());
    }

    @Test
    public void shouldSearchActiveUsers() throws Exception {
        List<User> users = userRepository
            .search(
                new UserCriteria.Builder().statuses(UserStatus.ACTIVE).build(),
                new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build()
            )
            .getContent();

        Assert.assertNotNull(users);
        assertEquals("Invalid user numbers in find active", 9, users.size());
    }

    @Test
    public void findUserBySourceTest() throws Exception {
        Optional<User> user = userRepository.findBySource("gravitee", "user1", "DEV");
        Assert.assertTrue(user.isPresent());
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateUnknownUser() throws Exception {
        User unknownUser = new User();
        unknownUser.setId("unknown");
        userRepository.update(unknownUser);
        fail("An unknown user should not be updated");
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateNull() throws Exception {
        userRepository.update(null);
        fail("A null user should not be updated");
    }

    @Test
    public void shouldFindById() throws Exception {
        final Optional<User> optionalUser = userRepository.findById("user1");

        assertTrue(optionalUser.isPresent());
        assertEquals("User not found by its id", "user1", optionalUser.get().getId());
    }

    @Test
    public void shouldFindByIds() throws Exception {
        final Set<User> users = userRepository.findByIds(asList("user1", "user5"));

        assertNotNull(users);
        assertEquals(2, users.size());
        assertTrue(users.stream().map(User::getId).toList().containsAll(asList("user1", "user5")));
    }

    @Test
    public void shouldDelete() throws Exception {
        assertTrue("user2delete exists", userRepository.findById("user2delete").isPresent());
        userRepository.delete("user2delete");
        assertFalse("user2delete not exists", userRepository.findById("user2delete").isPresent());
    }

    @Test
    public void should_delete_by_organization_id() throws Exception {
        Page<User> usersBeforeDelete = userRepository.search(
            new UserCriteria.Builder().organizationId("ToBeDeleted").build(),
            new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build()
        );

        List<String> deleted = userRepository.deleteByOrganizationId("ToBeDeleted");

        long nbUsersAfterDelete = userRepository
            .search(
                new UserCriteria.Builder().organizationId("ToBeDeleted").build(),
                new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build()
            )
            .getTotalElements();
        assertEquals(usersBeforeDelete.getTotalElements(), deleted.size());
        assertEquals(usersBeforeDelete.getContent().size(), deleted.size());
        assertTrue(usersBeforeDelete.getContent().stream().map(User::getId).toList().containsAll(deleted));
        assertEquals(0, nbUsersAfterDelete);
    }

    @Test
    public void shouldFailUniqueConstraintOrgIdSourceSourceId() throws Exception {
        final Callable<User> createUser = () -> {
            final var user = new User();

            // this triplet must be unique
            user.setOrganizationId("DEFAULT");
            user.setSource("gravitee");
            user.setSourceId("user@mail.com");

            user.setId(String.valueOf(new java.util.Random().nextInt()));
            user.setCreatedAt(new Date());
            user.setUpdatedAt(user.getCreatedAt());
            user.setEmail("user@mail.com");
            user.setStatus(UserStatus.ACTIVE);
            user.setLoginCount(123);
            user.setFirstConnectionAt(new Date(1439052010883L));
            user.setNewsletterSubscribed(false);

            return userRepository.create(user);
        };

        final var initialSize = userRepository.findAll().size();
        // first creation succeeds
        assertNotNull(createUser.call());
        // second creation fails
        assertThrows(TechnicalException.class, createUser::call);
        // only one user was created
        assertEquals(initialSize + 1, userRepository.findAll().size());
    }
}
