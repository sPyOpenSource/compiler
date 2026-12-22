from PIL import Image

# Open the JPG image and ensure it is in RGB mode
with Image.open("mouse.png") as img:
    rgb_img = img.convert("RGB")
    # Save as binary PPM (P6)
    rgb_img.save("output.ppm", format="PPM")

