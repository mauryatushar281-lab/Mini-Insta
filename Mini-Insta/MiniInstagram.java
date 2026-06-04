import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal Instagram-like service (in-memory).
 * Features:
 * - createUser
 * - postPhoto (postId is provided by caller for simplicity)
 * - follow / unfollow
 * - like / unlike
 * - comment
 * - getNewsFeed (returns up to N most recent posts from user + followees)
 * - getUserPosts
 * - searchByTag
 *
 * Note: This is single-process, in-memory, not persistent, and not thread-safe.
 * You can extend with persistence, media storage, and concurrency controls.
 */
public class MiniInstagram {

    /* --- Data models --- */

    static class Comment {
        final int userId;
        final String text;
        final int time;

        public Comment(int userId, String text, int time) {
            this.userId = userId;
            this.text = text;
            this.time = time;
        }

        @Override
        public String toString() {
            return "Comment{user=" + userId + ", text=" + text + "}";
        }
    }

    static class Post {
        final int postId;
        final int ownerId;
        final String caption;
        final Set<String> tags;
        final int time; // monotonic timestamp
        Post next; // link to previous post (most-recent-first) of same user

        // interaction containers
        final Set<Integer> likes = new HashSet<>();
        final List<Comment> comments = new ArrayList<>();

        public Post(int postId, int ownerId, String caption, Set<String> tags, int time) {
            this.postId = postId;
            this.ownerId = ownerId;
            this.caption = caption;
            this.tags = tags == null ? Collections.emptySet() : new HashSet<>(tags);
            this.time = time;
            this.next = null;
        }

        @Override
        public String toString() {
            return "Post{" + postId + ", owner=" + ownerId + ", time=" + time + ", caption=" + caption +
                    ", likes=" + likes.size() + ", comments=" + comments.size() + "}";
        }
    }

    /* --- Storage --- */

    private final Map<Integer, Post> userPostHead = new HashMap<>(); // userId -> head (most recent) post
    private final Map<Integer, Set<Integer>> follows = new HashMap<>(); // followerId -> followeeIds (includes self)
    private final Map<Integer, Post> postsById = new HashMap<>(); // postId -> Post
    private final Map<String, Set<Post>> tagIndex = new HashMap<>(); // tag -> set of Posts
    private final Set<Integer> users = new HashSet<>();

    private final AtomicInteger clock = new AtomicInteger(0);
    private static final int DEFAULT_FEED_SIZE = 10;

    /* --- User operations --- */

    public void createUser(int userId) {
        if (users.contains(userId))
            return;
        users.add(userId);
        follows.put(userId, new HashSet<>(Collections.singleton(userId))); // follow self
        userPostHead.put(userId, null);
    }

    private void ensureUserExists(int userId) {
        if (!users.contains(userId))
            createUser(userId);
    }

    public void follow(int followerId, int followeeId) {
        ensureUserExists(followerId);
        ensureUserExists(followeeId);
        follows.get(followerId).add(followeeId);
    }

    public void unfollow(int followerId, int followeeId) {
        if (!follows.containsKey(followerId) || followerId == followeeId)
            return;
        follows.get(followerId).remove(followeeId);
    }

    /* --- Post operations --- */

    public void postPhoto(int userId, int postId, String caption, Set<String> tags) {
        ensureUserExists(userId);
        if (postsById.containsKey(postId))
            throw new IllegalArgumentException("postId already exists");

        int t = clock.incrementAndGet();
        Post p = new Post(postId, userId, caption, tags, t);

        // prepend to user's post list
        p.next = userPostHead.get(userId);
        userPostHead.put(userId, p);

        postsById.put(postId, p);

        // add to tag index
        if (tags != null) {
            for (String tag : tags) {
                tagIndex.computeIfAbsent(tag.toLowerCase(), k -> new HashSet<>()).add(p);
            }
        }
    }

    public List<Post> getUserPosts(int userId, int limit) {
        List<Post> res = new ArrayList<>();
        Post cur = userPostHead.getOrDefault(userId, null);
        while (cur != null && res.size() < limit) {
            res.add(cur);
            cur = cur.next;
        }
        return res;
    }

    /* --- Feed generation (k-way merge using priority queue) --- */

    public List<Post> getNewsFeed(int userId, int limit) {
        if (!users.contains(userId))
            return Collections.emptyList();
        Set<Integer> followees = follows.getOrDefault(userId, Collections.singleton(userId));
        PriorityQueue<Post> pq = new PriorityQueue<>((a, b) -> b.time - a.time); // max-heap by time

        // push head post of each followee
        for (int f : followees) {
            Post head = userPostHead.get(f);
            if (head != null)
                pq.offer(head);
        }

        List<Post> feed = new ArrayList<>();
        while (!pq.isEmpty() && feed.size() < limit) {
            Post top = pq.poll();
            feed.add(top);
            if (top.next != null)
                pq.offer(top.next);
        }
        return feed;
    }

    public List<Post> getNewsFeed(int userId) {
        return getNewsFeed(userId, DEFAULT_FEED_SIZE);
    }

    /* --- Interactions --- */

    public void likePost(int userId, int postId) {
        ensureUserExists(userId);
        Post p = postsById.get(postId);
        if (p == null)
            throw new IllegalArgumentException("post not found");
        p.likes.add(userId);
    }

    public void unlikePost(int userId, int postId) {
        Post p = postsById.get(postId);
        if (p == null)
            return;
        p.likes.remove(userId);
    }

    public void addComment(int userId, int postId, String text) {
        ensureUserExists(userId);
        Post p = postsById.get(postId);
        if (p == null)
            throw new IllegalArgumentException("post not found");
        int t = clock.incrementAndGet();
        p.comments.add(new Comment(userId, text, t));
    }

    public List<Comment> getComments(int postId) {
        Post p = postsById.get(postId);
        if (p == null)
            return Collections.emptyList();
        return Collections.unmodifiableList(p.comments);
    }

    /* --- Search --- */

    public List<Post> searchByTag(String tag, int limit) {
        if (tag == null)
            return Collections.emptyList();
        Set<Post> set = tagIndex.getOrDefault(tag.toLowerCase(), Collections.emptySet());
        // return newest first (sort by time desc)
        List<Post> list = new ArrayList<>(set);
        list.sort((a, b) -> b.time - a.time);
        return list.subList(0, Math.min(limit, list.size()));
    }

    /* --- Utilities and demo --- */

    public void printPostSummary(Post p) {
        System.out.println(p + " tags=" + p.tags + " likes=" + p.likes + " comments=" + p.comments.size());
    }

    public static void main(String[] args) {
        MiniInstagram ig = new MiniInstagram();

        // create users
        ig.createUser(1);
        ig.createUser(2);
        ig.createUser(3);

        // relationships
        ig.follow(1, 2);
        ig.follow(1, 3);
        ig.follow(2, 3);

        // posts
        ig.postPhoto(2, 101, "Sunset at the beach", new HashSet<>(Arrays.asList("sunset", "beach")));
        ig.postPhoto(3, 102, "Breakfast time", new HashSet<>(Arrays.asList("food", "breakfast")));
        ig.postPhoto(1, 103, "My new shoes", new HashSet<>(Arrays.asList("fashion", "shoes")));
        ig.postPhoto(3, 104, "Hiking day", new HashSet<>(Arrays.asList("nature", "hike")));

        // interactions
        ig.likePost(1, 101);
        ig.likePost(2, 103);
        ig.addComment(1, 102, "Looks yummy!");
        ig.addComment(3, 101, "Nice shot!");

        // feed for user 1
        System.out.println("User 1 feed:");
        for (Post p : ig.getNewsFeed(1)) {
            ig.printPostSummary(p);
        }

        // search by tag
        System.out.println("\nSearch #hike:");
        for (Post p : ig.searchByTag("hike", 10)) {
            ig.printPostSummary(p);
        }

        // user 2 timeline
        System.out.println("\nUser 2 posts:");
        for (Post p : ig.getUserPosts(2, 10))
            ig.printPostSummary(p);
    }
}
