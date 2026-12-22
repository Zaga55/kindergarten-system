package ru.ithub.app;

public record KidApplication(long id, long parentId, String childName,
                             String groupName, int age, boolean approved) {
}
